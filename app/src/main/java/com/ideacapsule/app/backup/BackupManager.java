package com.ideacapsule.app.backup;

import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.util.JsonReader;
import android.util.JsonToken;
import android.util.JsonWriter;

import com.ideacapsule.app.data.entity.Attachment;
import com.ideacapsule.app.data.entity.Capsule;
import com.ideacapsule.app.data.entity.Category;
import com.ideacapsule.app.data.entity.Reminder;
import com.ideacapsule.app.data.repository.CapsuleRepository;
import com.ideacapsule.app.data.repository.CapsuleRepository.BackupSnapshot;
import com.ideacapsule.app.sharing.AttachmentFiles;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FilterReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** SAF backup and merge operations. Call on the application's storage executor. */
public final class BackupManager {
    private static final String FORMAT = "IdeaCapsule";
    private static final int VERSION = 1;
    private static final int CHUNK_BYTES = 12_288;
    private static final int CHUNK_CHARS = CHUNK_BYTES / 3 * 4;
    private static final int MAX_ROWS = 20_000;
    private static final int MAX_FIELD_CHARS = 524_288;
    private static final long MAX_METADATA_CHARS = 12L * 1024L * 1024L;
    private static final long MAX_JSON_CHARS = 512L * 1024L * 1024L;
    private static final long LAST_DATE = 253_402_300_799_999L;

    private BackupManager() {
    }

    public static final class ImportResult {
        public final int inserted;
        public final int duplicates;

        private ImportResult(int inserted, int duplicates) {
            this.inserted = inserted;
            this.duplicates = duplicates;
        }
    }

    public static void exportJson(Context context, Uri destination, CapsuleRepository repository) throws IOException {
        BackupSnapshot snapshot = repository.backupSnapshot();
        verifyExport(context, snapshot);
        try (JsonWriter json = new JsonWriter(destination(context, destination))) {
            json.beginObject();
            json.name("format").value(FORMAT);
            json.name("version").value(VERSION);
            json.name("exported_at").value(System.currentTimeMillis());
            json.name("categories").beginArray();
            for (Category category : snapshot.categories) {
                writeCategory(json, category);
            }
            json.endArray();
            json.name("capsules").beginArray();
            for (Capsule capsule : snapshot.capsules) {
                writeCapsule(json, capsule);
            }
            json.endArray();
            json.name("attachments").beginArray();
            for (Attachment attachment : snapshot.attachments) {
                writeAttachment(json, AttachmentFiles.resolve(context, attachment), attachment);
            }
            json.endArray();
            json.name("reminders").beginArray();
            for (Reminder reminder : snapshot.reminders) {
                writeReminder(json, reminder);
            }
            json.endArray();
            json.endObject();
        }
    }

    public static void exportMarkdown(Context context, Uri destination, CapsuleRepository repository) throws IOException {
        BackupSnapshot snapshot = repository.backupSnapshot();
        Map<String, String> categories = new HashMap<>();
        for (Category category : snapshot.categories) {
            categories.put(category.id, category.name);
        }
        Map<String, List<Attachment>> byCapsule = new HashMap<>();
        for (Attachment attachment : snapshot.attachments) {
            byCapsule.computeIfAbsent(attachment.capsuleId, key -> new ArrayList<>()).add(attachment);
        }
        try (Writer out = destination(context, destination)) {
            out.write("# 随手胶囊\n\n");
            for (Capsule capsule : snapshot.capsules) {
                String heading = oneLine(capsule.title);
                if (heading.isEmpty()) {
                    heading = capsule.type == Capsule.TYPE_TODO ? "待办" : "胶囊";
                }
                out.write("## " + heading + "\n\n");
                out.write("- 创建时间 " + Instant.ofEpochMilli(capsule.createdAt) + "\n");
                String category = categories.get(capsule.categoryId);
                if (category != null) {
                    out.write("- 分类 " + oneLine(category) + "\n");
                }
                if (capsule.deleted) {
                    out.write("- 已删除\n");
                } else if (capsule.archived) {
                    out.write("- 已归档\n");
                }
                if (capsule.type == Capsule.TYPE_TODO) {
                    out.write(capsule.completed ? "- [x] 已完成\n" : "- [ ] 待完成\n");
                }
                if (capsule.pinned) {
                    out.write("- 已置顶\n");
                }
                if (capsule.urgent) {
                    out.write("- 紧急\n");
                }
                if (capsule.reminderTime != null) {
                    out.write("- 提醒 " + Instant.ofEpochMilli(capsule.reminderTime) + "\n");
                }
                out.write("\n");
                if (!capsule.content.isEmpty()) {
                    out.write(capsule.content);
                    out.write("\n\n");
                }
                for (Attachment attachment : byCapsule.getOrDefault(capsule.id, List.of())) {
                    out.write("- 附件 " + oneLine(attachment.fileName) + "（" + attachment.fileSize + " 字节）\n");
                }
                out.write("\n---\n\n");
            }
        }
    }

    public static ImportResult importJson(Context context, Uri source, CapsuleRepository repository) throws IOException {
        Contents contents = new Contents();
        boolean committed = false;
        try {
            try (JsonReader json = new JsonReader(new GuardedReader(new InputStreamReader(
                    source(context, source), StandardCharsets.UTF_8.newDecoder())))) {
                readDocument(context, json, contents);
            }
            validateRelations(contents);
            int inserted = repository.importData(contents.categories, contents.capsules,
                    contents.attachments, contents.reminders);
            committed = true;
            int duplicates = contents.capsules.size() - inserted;
            if (duplicates > 0) {
                deleteSkippedCopies(context, repository, contents.attachments);
            }
            return new ImportResult(inserted, duplicates);
        } catch (IllegalStateException | IllegalArgumentException e) {
            throw new IOException("备份格式无效或与现有数据冲突", e);
        } finally {
            if (!committed) {
                for (Attachment attachment : contents.attachments) {
                    AttachmentFiles.delete(context, attachment);
                }
            }
        }
    }

    private static void deleteSkippedCopies(Context context, CapsuleRepository repository, List<Attachment> staged) {
        Set<String> persistedPaths = new HashSet<>();
        try {
            for (Attachment attachment : repository.allAttachments()) {
                persistedPaths.add(attachment.filePath);
            }
        } catch (RuntimeException e) {
            // A database read failure cannot be used as evidence that a file is orphaned.
            return;
        }
        for (Attachment attachment : staged) {
            if (!persistedPaths.contains(attachment.filePath)) {
                AttachmentFiles.delete(context, attachment);
            }
        }
    }

    private static Writer destination(Context context, Uri uri) throws IOException {
        checkContentUri(uri);
        OutputStream output = context.getContentResolver().openOutputStream(uri, "wt");
        if (output == null) {
            throw new IOException("无法写入所选文件");
        }
        return new BufferedWriter(new OutputStreamWriter(output, StandardCharsets.UTF_8));
    }

    private static InputStream source(Context context, Uri uri) throws IOException {
        checkContentUri(uri);
        InputStream input = context.getContentResolver().openInputStream(uri);
        if (input == null) {
            throw new IOException("无法读取所选文件");
        }
        return input;
    }

    private static void checkContentUri(Uri uri) throws IOException {
        if (uri == null || !ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())) {
            throw new IOException("请选择系统文件选择器提供的文件");
        }
    }

    private static void verifyExport(Context context, BackupSnapshot snapshot) throws IOException {
        checkRowCount(snapshot.categories.size());
        checkRowCount(snapshot.capsules.size());
        checkRowCount(snapshot.attachments.size());
        checkRowCount(snapshot.reminders.size());
        Budget budget = new Budget();
        for (Category category : snapshot.categories) {
            budget.text(category.id, category.name);
        }
        for (Capsule capsule : snapshot.capsules) {
            budget.text(capsule.id, capsule.categoryId, capsule.content, capsule.title);
        }
        for (Reminder reminder : snapshot.reminders) {
            budget.text(reminder.id, reminder.capsuleId);
        }
        for (Attachment attachment : snapshot.attachments) {
            budget.text(attachment.id, attachment.capsuleId, attachment.fileName, attachment.mimeType);
            File file = AttachmentFiles.resolve(context, attachment);
            if (file.length() != attachment.fileSize || attachment.fileSize > AttachmentFiles.MAX_FILE_BYTES) {
                throw new IOException("附件大小与记录不一致或超过备份限制");
            }
            budget.bytes(attachment.fileSize);
        }
    }

    private static void writeCategory(JsonWriter out, Category category) throws IOException {
        out.beginObject();
        out.name("id").value(category.id);
        out.name("name").value(category.name);
        out.name("color").value(category.color);
        out.name("sort_order").value(category.sortOrder);
        out.name("created_at").value(category.createdAt);
        out.name("updated_at").value(category.updatedAt);
        out.endObject();
    }

    private static void writeCapsule(JsonWriter out, Capsule capsule) throws IOException {
        out.beginObject();
        out.name("id").value(capsule.id);
        out.name("title").value(capsule.title);
        out.name("content").value(capsule.content);
        out.name("type").value(capsule.type);
        out.name("category_id").value(capsule.categoryId);
        out.name("color").value(capsule.color);
        out.name("pinned").value(capsule.pinned);
        out.name("completed").value(capsule.completed);
        out.name("urgent").value(capsule.urgent);
        out.name("archived").value(capsule.archived);
        out.name("deleted").value(capsule.deleted);
        out.name("sort_order").value(capsule.sortOrder);
        out.name("reminder_time").value(capsule.reminderTime);
        out.name("created_at").value(capsule.createdAt);
        out.name("updated_at").value(capsule.updatedAt);
        out.name("deleted_at").value(capsule.deletedAt);
        out.endObject();
    }

    private static void writeAttachment(JsonWriter out, File file, Attachment attachment) throws IOException {
        out.beginObject();
        out.name("id").value(attachment.id);
        out.name("capsule_id").value(attachment.capsuleId);
        out.name("file_name").value(attachment.fileName);
        out.name("mime_type").value(attachment.mimeType);
        out.name("file_size").value(attachment.fileSize);
        out.name("created_at").value(attachment.createdAt);
        out.name("data").beginArray();
        try (InputStream input = new FileInputStream(file)) {
            byte[] chunk = new byte[CHUNK_BYTES];
            long bytes = 0;
            int length;
            while ((length = input.read(chunk)) != -1) {
                bytes += length;
                if (bytes > attachment.fileSize) {
                    throw new IOException("附件在导出过程中发生变化");
                }
                out.value(Base64.getEncoder().encodeToString(length == chunk.length
                        ? chunk : Arrays.copyOf(chunk, length)));
            }
            if (bytes != attachment.fileSize) {
                throw new IOException("附件在导出过程中发生变化");
            }
        }
        out.endArray();
        out.endObject();
    }

    private static void writeReminder(JsonWriter out, Reminder reminder) throws IOException {
        out.beginObject();
        out.name("id").value(reminder.id);
        out.name("capsule_id").value(reminder.capsuleId);
        out.name("reminder_time").value(reminder.reminderTime);
        out.name("status").value(reminder.status);
        out.name("repeat_type").value(reminder.repeatType);
        out.name("created_at").value(reminder.createdAt);
        out.name("updated_at").value(reminder.updatedAt);
        out.endObject();
    }

    private static void readDocument(Context context, JsonReader in, Contents contents) throws IOException {
        Set<String> fields = new HashSet<>();
        in.beginObject();
        while (in.hasNext()) {
            String field = in.nextName();
            if (!fields.add(field)) {
                throw invalid();
            }
            switch (field) {
                case "format" -> {
                    if (in.peek() != JsonToken.STRING || !FORMAT.equals(in.nextString())) {
                        throw invalid();
                    }
                }
                case "version" -> {
                    if (in.peek() != JsonToken.NUMBER || !Integer.toString(VERSION).equals(in.nextString())) {
                        throw new IOException("备份文件版本不受支持");
                    }
                }
                case "exported_at" -> {
                    if (in.peek() != JsonToken.NUMBER) {
                        throw invalid();
                    }
                    validateDate(parseInteger(in.nextString()), false);
                }
                case "categories" -> readRows(in, contents.categories,
                        () -> readCategory(readFields(in, contents.budget, null)));
                case "capsules" -> readRows(in, contents.capsules,
                        () -> readCapsule(readFields(in, contents.budget, null)));
                case "attachments" -> readRows(in, contents.attachments,
                        () -> readAttachment(context, in, contents.budget));
                case "reminders" -> readRows(in, contents.reminders,
                        () -> readReminder(readFields(in, contents.budget, null)));
                default -> throw invalid();
            }
        }
        in.endObject();
        if (fields.size() != 7 || in.peek() != JsonToken.END_DOCUMENT) {
            throw invalid();
        }
    }

    private interface RowReader<T> {
        T read() throws IOException;
    }

    private static <T> void readRows(JsonReader in, List<T> rows, RowReader<T> reader) throws IOException {
        in.beginArray();
        while (in.hasNext()) {
            checkRowCount(rows.size() + 1);
            rows.add(reader.read());
        }
        in.endArray();
    }

    private static void checkRowCount(int count) throws IOException {
        if (count > MAX_ROWS) {
            throw new IOException("备份中的单类记录超过 20000 条");
        }
    }

    private static Values readFields(JsonReader in, Budget budget, AttachmentFiles.StagedFile payload)
            throws IOException {
        Values values = new Values();
        in.beginObject();
        while (in.hasNext()) {
            String name = in.nextName();
            if (name.length() > 32 || values.fields.size() >= 16 || values.fields.containsKey(name)) {
                throw invalid();
            }
            Object value;
            if (payload != null && "data".equals(name)) {
                value = readPayload(in, budget, payload);
            } else {
                switch (in.peek()) {
                    case BOOLEAN -> value = in.nextBoolean();
                    case NUMBER -> value = parseInteger(in.nextString());
                    case STRING -> {
                        String text = in.nextString();
                        budget.text(text);
                        value = text;
                    }
                    case NULL -> {
                        in.nextNull();
                        value = null;
                    }
                    default -> throw invalid();
                }
            }
            values.fields.put(name, value);
        }
        in.endObject();
        return values;
    }

    private static Category readCategory(Values values) throws IOException {
        values.expect(6);
        Category category = new Category();
        category.id = values.id("id", false);
        category.name = values.text("name", false);
        if (category.name.trim().isEmpty()) {
            throw invalid();
        }
        category.color = values.integer("color");
        category.sortOrder = values.number("sort_order", false);
        category.createdAt = values.date("created_at", false);
        category.updatedAt = values.date("updated_at", false);
        return category;
    }

    private static Capsule readCapsule(Values values) throws IOException {
        values.expect(16);
        Capsule capsule = new Capsule();
        capsule.id = values.id("id", false);
        capsule.title = values.text("title", false);
        capsule.content = values.text("content", false);
        capsule.type = values.integer("type");
        if (capsule.type != Capsule.TYPE_NOTE && capsule.type != Capsule.TYPE_TODO) {
            throw invalid();
        }
        capsule.categoryId = values.id("category_id", true);
        capsule.color = values.integer("color");
        capsule.pinned = values.bool("pinned");
        capsule.completed = values.bool("completed");
        capsule.urgent = values.bool("urgent");
        capsule.archived = values.bool("archived");
        capsule.deleted = values.bool("deleted");
        capsule.sortOrder = values.number("sort_order", false);
        capsule.reminderTime = values.date("reminder_time", true);
        capsule.createdAt = values.date("created_at", false);
        capsule.updatedAt = values.date("updated_at", false);
        capsule.deletedAt = values.date("deleted_at", true);
        if (capsule.deleted != (capsule.deletedAt != null)) {
            throw invalid();
        }
        return capsule;
    }

    private static Attachment readAttachment(Context context, JsonReader in, Budget budget) throws IOException {
        try (AttachmentFiles.StagedFile staged = AttachmentFiles.stage(context)) {
            Values values = readFields(in, budget, staged);
            values.expect(7);
            String id = values.id("id", false);
            String capsuleId = values.id("capsule_id", false);
            String name = values.text("file_name", false);
            String mimeType = values.text("mime_type", false);
            long declared = values.number("file_size", false);
            long decoded = values.number("data", false);
            if (name.trim().isEmpty() || name.length() > 320 || mimeType.length() > 255 || declared != decoded) {
                throw invalid();
            }
            Attachment attachment = staged.finish(id, name, mimeType, values.date("created_at", false));
            attachment.capsuleId = capsuleId;
            return attachment;
        }
    }

    private static long readPayload(JsonReader in, Budget budget, AttachmentFiles.StagedFile staged) throws IOException {
        long size = 0;
        try (OutputStream output = staged.open()) {
            in.beginArray();
            while (in.hasNext()) {
                if (in.peek() != JsonToken.STRING) {
                    throw invalid();
                }
                String text = in.nextString();
                if (text.isEmpty() || text.length() > CHUNK_CHARS) {
                    throw invalid();
                }
                byte[] bytes = Base64.getDecoder().decode(text);
                size += bytes.length;
                if (size > AttachmentFiles.MAX_FILE_BYTES) {
                    throw new IOException("单个附件超过 64 MiB");
                }
                budget.bytes(bytes.length);
                output.write(bytes);
            }
            in.endArray();
        }
        return size;
    }

    private static Reminder readReminder(Values values) throws IOException {
        values.expect(7);
        Reminder reminder = new Reminder();
        reminder.id = values.id("id", false);
        reminder.capsuleId = values.id("capsule_id", false);
        reminder.reminderTime = validateDate(values.number("reminder_time", false), true);
        reminder.status = values.integer("status");
        reminder.repeatType = values.integer("repeat_type");
        reminder.createdAt = values.date("created_at", false);
        reminder.updatedAt = values.date("updated_at", false);
        if ((reminder.status != Reminder.STATUS_PENDING && reminder.status != Reminder.STATUS_DELIVERED
                && reminder.status != Reminder.STATUS_CANCELED) || reminder.repeatType != Reminder.REPEAT_NONE) {
            throw invalid();
        }
        return reminder;
    }

    private static void validateRelations(Contents contents) throws IOException {
        Set<String> categoryIds = new HashSet<>();
        Set<String> attachmentIds = new HashSet<>();
        Set<String> reminderIds = new HashSet<>();
        Set<String> remindedCapsules = new HashSet<>();
        Map<String, Capsule> capsules = new HashMap<>();
        for (Category category : contents.categories) {
            if (!categoryIds.add(category.id)) {
                throw invalid();
            }
        }
        for (Capsule capsule : contents.capsules) {
            if (capsules.put(capsule.id, capsule) != null
                    || (capsule.categoryId != null && !categoryIds.contains(capsule.categoryId))) {
                throw invalid();
            }
        }
        for (Attachment attachment : contents.attachments) {
            if (!attachmentIds.add(attachment.id) || !capsules.containsKey(attachment.capsuleId)) {
                throw invalid();
            }
        }
        for (Reminder reminder : contents.reminders) {
            Capsule capsule = capsules.get(reminder.capsuleId);
            if (!reminderIds.add(reminder.id) || !remindedCapsules.add(reminder.capsuleId)
                    || capsule == null || capsule.reminderTime == null || capsule.reminderTime != reminder.reminderTime) {
                throw invalid();
            }
        }
    }

    private static long parseInteger(String value) throws IOException {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw invalid();
        }
    }

    private static long validateDate(long value, boolean positive) throws IOException {
        if (value < (positive ? 1 : 0) || value > LAST_DATE) {
            throw invalid();
        }
        return value;
    }

    private static IOException invalid() {
        return new IOException("备份字段、数据类型或记录关联无效");
    }

    static String oneLine(String value) {
        String line = value.replace('\r', ' ').replace('\n', ' ').trim();
        StringBuilder escaped = new StringBuilder(line.length());
        String syntax = "\\`*_{}[]()#+-.!|<>";
        for (int index = 0; index < line.length(); index++) {
            char letter = line.charAt(index);
            if (syntax.indexOf(letter) >= 0) {
                escaped.append('\\');
            }
            escaped.append(letter);
        }
        return escaped.toString();
    }

    private static final class Contents {
        final List<Category> categories = new ArrayList<>();
        final List<Capsule> capsules = new ArrayList<>();
        final List<Attachment> attachments = new ArrayList<>();
        final List<Reminder> reminders = new ArrayList<>();
        final Budget budget = new Budget();
    }

    private static final class Values {
        final Map<String, Object> fields = new HashMap<>();

        void expect(int count) throws IOException {
            if (fields.size() != count) {
                throw invalid();
            }
        }

        private Object get(String name) throws IOException {
            if (!fields.containsKey(name)) {
                throw invalid();
            }
            return fields.get(name);
        }

        String text(String name, boolean nullable) throws IOException {
            Object value = get(name);
            if (value instanceof String || (nullable && value == null)) {
                return (String) value;
            }
            throw invalid();
        }

        String id(String name, boolean nullable) throws IOException {
            String value = text(name, nullable);
            if (value != null && (value.isEmpty() || value.length() > 128 || !value.matches("[A-Za-z0-9_-]+"))) {
                throw invalid();
            }
            return value;
        }

        Long number(String name, boolean nullable) throws IOException {
            Object value = get(name);
            if (value instanceof Long || (nullable && value == null)) {
                return (Long) value;
            }
            throw invalid();
        }

        int integer(String name) throws IOException {
            long value = number(name, false);
            if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
                throw invalid();
            }
            return (int) value;
        }

        boolean bool(String name) throws IOException {
            Object value = get(name);
            if (value instanceof Boolean) {
                return (Boolean) value;
            }
            throw invalid();
        }

        Long date(String name, boolean nullable) throws IOException {
            Long value = number(name, nullable);
            return value == null ? null : validateDate(value, nullable);
        }
    }

    private static final class Budget {
        private long metadata;
        private long fileBytes;

        void text(String... values) throws IOException {
            for (String value : values) {
                if (value != null) {
                    metadata += value.length();
                    if (value.length() > MAX_FIELD_CHARS || metadata > MAX_METADATA_CHARS) {
                        throw new IOException("备份中的文字超过大小限制");
                    }
                }
            }
        }

        void bytes(long bytes) throws IOException {
            fileBytes += bytes;
            if (fileBytes > AttachmentFiles.MAX_TOTAL_BYTES) {
                throw new IOException("备份附件总大小超过 256 MiB");
            }
        }
    }

    /** Bounds raw JSON, including escaped strings, before JsonReader allocates decoded strings. */
    static final class GuardedReader extends FilterReader {
        private long total;
        private int quotedLength;
        private boolean quoted;
        private boolean escaped;

        GuardedReader(Reader input) {
            super(input);
        }

        @Override
        public int read(char[] buffer, int offset, int length) throws IOException {
            int read = super.read(buffer, offset, length);
            for (int index = 0; index < read; index++) {
                check(buffer[offset + index]);
            }
            return read;
        }

        @Override
        public int read() throws IOException {
            int read = super.read();
            if (read != -1) {
                check((char) read);
            }
            return read;
        }

        private void check(char letter) throws IOException {
            if (++total > MAX_JSON_CHARS) {
                throw new IOException("备份文件超过大小限制");
            }
            if (!quoted) {
                if (letter == '"') {
                    quoted = true;
                    quotedLength = 0;
                }
                return;
            }
            if (escaped) {
                escaped = false;
            } else if (letter == '\\') {
                escaped = true;
            } else if (letter == '"') {
                quoted = false;
                return;
            }
            if (++quotedLength > 6 * MAX_FIELD_CHARS) {
                throw new IOException("备份中的文字超过大小限制");
            }
        }
    }
}

package com.ideacapsule.app.sharing;

import android.app.Activity;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import com.ideacapsule.app.data.entity.Attachment;
import com.ideacapsule.app.data.entity.Capsule;

import java.io.Closeable;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

public final class AttachmentFiles {
    public static final long MAX_FILE_BYTES = 64L * 1024L * 1024L;
    public static final long MAX_TOTAL_BYTES = 256L * 1024L * 1024L;
    private static final String DIRECTORY = "attachments";
    private static final String BINARY = "application/octet-stream";
    private static final Pattern MIME_TYPE = Pattern.compile("[a-zA-Z0-9!#$&^_.+-]+/[a-zA-Z0-9!#$&^_.+-]+");

    private AttachmentFiles() {
    }

    public static Attachment save(Context context, InputStream input, String displayName, String mimeType)
            throws IOException {
        return save(context, input, displayName, mimeType, MAX_FILE_BYTES);
    }

    static Attachment save(Context context, InputStream input, String displayName, String mimeType,
                           long limit) throws IOException {
        try (StagedFile staged = stage(context)) {
            try (OutputStream output = staged.open()) {
                byte[] buffer = new byte[16_384];
                long size = 0;
                int read;
                while ((read = input.read(buffer)) != -1) {
                    size += read;
                    if (size > Math.min(MAX_FILE_BYTES, limit)) {
                        throw new IOException("附件超过可保存的大小限制");
                    }
                    output.write(buffer, 0, read);
                }
            }
            return staged.finish(UUID.randomUUID().toString(), displayName, mimeType, System.currentTimeMillis());
        }
    }

    public static StagedFile stage(Context context) throws IOException {
        File root = root(context);
        Files.createDirectories(root.toPath());
        File directory = Files.createTempDirectory(root.toPath(), "item-").toFile();
        return new StagedFile(directory);
    }

    public static File resolve(Context context, Attachment attachment) throws IOException {
        File root = root(context).getCanonicalFile();
        String path = attachment.filePath;
        if (path == null || !path.startsWith(DIRECTORY + "/")) {
            throw new IOException("附件位置无效");
        }
        File file = new File(context.getFilesDir(), path).getCanonicalFile();
        if (!file.getPath().startsWith(root.getPath() + File.separator) || !file.isFile()) {
            throw new IOException("附件文件不存在");
        }
        return file;
    }

    public static void delete(Context context, Attachment attachment) {
        try {
            File file = resolve(context, attachment);
            Files.deleteIfExists(file.toPath());
            File parent = file.getParentFile();
            if (parent != null && !parent.equals(root(context).getCanonicalFile())) {
                Files.deleteIfExists(parent.toPath());
            }
        } catch (IOException ignored) {
            // The file may already have been removed.
        }
    }

    public static void open(Context context, Attachment attachment) {
        try {
            Uri uri = contentUri(context, attachment);
            Intent view = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, normalizeMime(attachment.mimeType));
            view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            view.setClipData(ClipData.newRawUri(attachment.fileName, uri));
            launchChooser(context, view, "打开附件");
        } catch (IOException | RuntimeException e) {
            Toast.makeText(context, "无法打开这个附件", Toast.LENGTH_SHORT).show();
        }
    }

    public static void share(Context context, Capsule capsule, List<Attachment> attachments) {
        try {
            Intent send = new Intent(attachments.size() > 1 ? Intent.ACTION_SEND_MULTIPLE : Intent.ACTION_SEND);
            if (!capsule.title.isEmpty()) {
                send.putExtra(Intent.EXTRA_SUBJECT, capsule.title);
            }
            if (!capsule.content.isEmpty()) {
                send.putExtra(Intent.EXTRA_TEXT, capsule.content);
            }
            send.setType("text/plain");
            if (!attachments.isEmpty()) {
                ArrayList<Uri> uris = new ArrayList<>(attachments.size());
                for (Attachment attachment : attachments) {
                    uris.add(contentUri(context, attachment));
                }
                ClipData clip = ClipData.newRawUri("胶囊附件", uris.get(0));
                for (int index = 1; index < uris.size(); index++) {
                    clip.addItem(new ClipData.Item(uris.get(index)));
                }
                if (uris.size() == 1) {
                    send.putExtra(Intent.EXTRA_STREAM, uris.get(0));
                } else {
                    send.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
                    if (!capsule.content.isEmpty()) {
                        ArrayList<CharSequence> text = new ArrayList<>();
                        text.add(capsule.content);
                        send.putCharSequenceArrayListExtra(Intent.EXTRA_TEXT, text);
                    }
                }
                send.setClipData(clip);
                send.setType(shareMime(attachments));
                send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            }
            launchChooser(context, send, "分享胶囊");
        } catch (IOException | RuntimeException e) {
            Toast.makeText(context, "无法分享这个胶囊", Toast.LENGTH_SHORT).show();
        }
    }

    private static String shareMime(List<Attachment> attachments) {
        String type = normalizeMime(attachments.get(0).mimeType);
        String major = type.substring(0, type.indexOf('/'));
        for (Attachment attachment : attachments) {
            String item = normalizeMime(attachment.mimeType);
            if (!item.startsWith(major + "/")) {
                return "*/*";
            }
            if (!item.equals(type)) {
                type = major + "/*";
            }
        }
        return type;
    }

    private static Uri contentUri(Context context, Attachment attachment) throws IOException {
        return FileProvider.getUriForFile(context, context.getPackageName() + ".files",
                resolve(context, attachment), attachment.fileName);
    }

    private static void launchChooser(Context context, Intent intent, String title) {
        Intent chooser = Intent.createChooser(intent, title);
        if (!(context instanceof Activity)) {
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        context.startActivity(chooser);
    }

    private static File root(Context context) {
        return new File(context.getFilesDir(), DIRECTORY);
    }

    static String cleanDisplayName(String raw) {
        if (raw == null) {
            return "附件";
        }
        String name = raw.replaceAll("[\\p{Cntrl}/\\\\]", "_").trim();
        if (name.isEmpty() || ".".equals(name) || "..".equals(name)) {
            return "附件";
        }
        return shortenName(name, 160);
    }

    private static String shortenName(String name, int maxCodePoints) {
        if (name.codePointCount(0, name.length()) <= maxCodePoints) {
            return name;
        }
        int dot = name.lastIndexOf('.');
        String suffix = dot > 0 && name.length() - dot <= 12 ? name.substring(dot) : "";
        return name.substring(0, name.offsetByCodePoints(0, maxCodePoints - suffix.length())) + suffix;
    }

    private static String normalizeMime(String mime) {
        return mime != null && mime.length() <= 255 && MIME_TYPE.matcher(mime).matches()
                ? mime.toLowerCase(Locale.ROOT) : BINARY;
    }

    public static final class StagedFile implements Closeable {
        private final File directory;
        private final File staging;
        private boolean finished;

        private StagedFile(File directory) {
            this.directory = directory;
            staging = new File(directory, ".copying");
        }

        public OutputStream open() throws IOException {
            return new FileOutputStream(staging);
        }

        public Attachment finish(String id, String displayName, String mimeType, long createdAt) throws IOException {
            String name = cleanDisplayName(displayName);
            String storedName = shortenName(name, 60);
            File destination = new File(directory, storedName);
            if (!destination.equals(staging)) {
                Files.move(staging.toPath(), destination.toPath());
            }
            Attachment attachment = new Attachment();
            attachment.id = id;
            attachment.fileName = name;
            attachment.filePath = DIRECTORY + "/" + directory.getName() + "/" + destination.getName();
            attachment.mimeType = normalizeMime(mimeType);
            attachment.fileSize = destination.length();
            attachment.createdAt = createdAt;
            finished = true;
            return attachment;
        }

        @Override
        public void close() throws IOException {
            if (!finished) {
                Files.deleteIfExists(staging.toPath());
                Files.deleteIfExists(directory.toPath());
            }
        }
    }
}

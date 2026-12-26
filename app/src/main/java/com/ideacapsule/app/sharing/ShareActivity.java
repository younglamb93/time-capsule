package com.ideacapsule.app.sharing;

import android.content.ClipData;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import com.ideacapsule.app.IdeaCapsuleApp;
import com.ideacapsule.app.R;
import com.ideacapsule.app.data.entity.Attachment;
import com.ideacapsule.app.data.entity.Capsule;
import com.ideacapsule.app.data.repository.CapsuleRepository;
import com.ideacapsule.app.ui.Insets;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Receives explicit share requests and copies granted content URIs into private app storage. */
public final class ShareActivity extends AppCompatActivity {
    private static final int MAX_ATTACHMENTS = 32;
    private static final int MAX_TEXT = 128_000;
    private static final String STATE_CAPSULE_ID = "capsule_id";

    private View saveButton;
    private View cancelButton;
    private View progress;
    private String capsuleId;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        SharePayload payload;
        try {
            payload = readPayload(getIntent());
        } catch (IOException e) {
            Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show();
            finish();
            return;
        } catch (RuntimeException e) {
            Toast.makeText(this, R.string.receive_share_invalid, Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        capsuleId = savedInstanceState == null ? UUID.randomUUID().toString()
                : savedInstanceState.getString(STATE_CAPSULE_ID, UUID.randomUUID().toString());
        setContentView(R.layout.activity_receive_share);
        Insets.apply(findViewById(R.id.receive_share_root));
        TextView preview = findViewById(R.id.receive_share_preview);
        String text = payload.text.isEmpty() ? payload.title : payload.text;
        preview.setText(text);
        preview.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);

        TextView files = findViewById(R.id.receive_share_files);
        files.setText(getResources().getQuantityString(R.plurals.receive_share_files, payload.uris.size(),
                payload.uris.size()));
        files.setVisibility(payload.uris.isEmpty() ? View.GONE : View.VISIBLE);

        saveButton = findViewById(R.id.receive_share_save);
        cancelButton = findViewById(R.id.receive_share_cancel);
        progress = findViewById(R.id.receive_share_progress);
        ShareState state = new ViewModelProvider(this).get(ShareState.class);
        setPending(state.pending);
        state.result.observe(this, result -> {
            if (result == null) {
                return;
            }
            state.result.setValue(null);
            state.pending = false;
            setPending(false);
            if (result.success) {
                Toast.makeText(this, R.string.receive_share_saved, Toast.LENGTH_SHORT).show();
                finish();
            } else {
                Toast.makeText(this, result.message, Toast.LENGTH_LONG).show();
            }
        });
        cancelButton.setOnClickListener(view -> finish());
        saveButton.setOnClickListener(view -> {
            if (!state.pending) {
                state.pending = true;
                setPending(true);
                state.save(getApplicationContext(), capsuleId, payload);
            }
        });
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (capsuleId != null) {
            outState.putString(STATE_CAPSULE_ID, capsuleId);
        }
    }

    private void setPending(boolean pending) {
        saveButton.setEnabled(!pending);
        cancelButton.setEnabled(!pending);
        progress.setVisibility(pending ? View.VISIBLE : View.INVISIBLE);
    }

    @SuppressWarnings("deprecation")
    private static SharePayload readPayload(Intent intent) throws IOException {
        String action = intent.getAction();
        if (!Intent.ACTION_SEND.equals(action) && !Intent.ACTION_SEND_MULTIPLE.equals(action)) {
            throw new IOException("无法读取这个分享请求");
        }
        Set<String> texts = new LinkedHashSet<>();
        Set<Uri> uris = new LinkedHashSet<>();
        String title = "";
        Bundle extras = intent.getExtras();
        if (extras != null) {
            Object text = extras.get(Intent.EXTRA_TEXT);
            if (text instanceof ArrayList<?>) {
                for (Object item : (ArrayList<?>) text) {
                    addText(texts, item);
                }
            } else {
                addText(texts, text);
            }
            Object stream = extras.get(Intent.EXTRA_STREAM);
            if (stream instanceof ArrayList<?>) {
                for (Object item : (ArrayList<?>) stream) {
                    addUri(uris, item);
                }
            } else {
                addUri(uris, stream);
            }
            Object subject = extras.get(Intent.EXTRA_SUBJECT);
            if (subject instanceof CharSequence) {
                CharSequence sequence = (CharSequence) subject;
                title = sequence.subSequence(0, Math.min(sequence.length(), 200)).toString().trim();
            }
        }
        ClipData clip = intent.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) {
                ClipData.Item item = clip.getItemAt(i);
                addText(texts, item.getText());
                addUri(uris, item.getUri());
            }
        }
        String text = String.join("\n", texts);
        if (text.length() > MAX_TEXT) {
            throw new IOException("分享文字过长，最多可保存 128000 个字符");
        }
        if (text.isEmpty() && title.isEmpty() && uris.isEmpty()) {
            throw new IOException("分享内容为空");
        }
        return new SharePayload(title, text, new ArrayList<>(uris), intent.getType());
    }

    private static void addText(Set<String> texts, Object value) throws IOException {
        if (value instanceof CharSequence) {
            CharSequence sequence = (CharSequence) value;
            if (sequence.length() > MAX_TEXT) {
                throw new IOException("分享文字过长，最多可保存 128000 个字符");
            }
            String text = sequence.toString();
            if (!text.trim().isEmpty()) {
                texts.add(text);
            }
        }
    }

    private static void addUri(Set<Uri> uris, Object value) throws IOException {
        if (value == null) {
            return;
        }
        if (!(value instanceof Uri) || !ContentResolver.SCHEME_CONTENT.equals(((Uri) value).getScheme())) {
            throw new IOException("发送应用没有提供可读取的附件，请通过其分享菜单重新选择");
        }
        uris.add((Uri) value);
        if (uris.size() > MAX_ATTACHMENTS) {
            throw new IOException("每次最多可保存 32 个附件");
        }
    }

    private static String displayName(ContentResolver resolver, Uri uri) {
        try (Cursor cursor = resolver.query(uri, new String[]{OpenableColumns.DISPLAY_NAME},
                null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                String name = cursor.getString(0);
                if (name != null && !name.isEmpty()) {
                    return name;
                }
            }
        } catch (RuntimeException ignored) {
            // Some providers expose a stream without display-name metadata.
        }
        return "附件";
    }

    private static String mimeType(ContentResolver resolver, Uri uri, String fallback) {
        try {
            String type = resolver.getType(uri);
            return type == null ? fallback : type;
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private static final class SharePayload {
        final String title;
        final String text;
        final List<Uri> uris;
        final String mimeType;

        SharePayload(String title, String text, List<Uri> uris, String mimeType) {
            this.title = title;
            this.text = text;
            this.uris = uris;
            this.mimeType = mimeType;
        }
    }

    public static final class ShareState extends ViewModel {
        private final MutableLiveData<SaveResult> result = new MutableLiveData<>();
        private boolean pending;

        private void save(Context context, String capsuleId, SharePayload payload) {
            CapsuleRepository repository = IdeaCapsuleApp.repository(context);
            repository.executor().execute(() -> {
                List<Attachment> attachments = new ArrayList<>();
                try {
                    if (repository.get(capsuleId) == null) {
                        ContentResolver resolver = context.getContentResolver();
                        long remaining = AttachmentFiles.MAX_TOTAL_BYTES;
                        for (Uri uri : payload.uris) {
                            String name = displayName(resolver, uri);
                            String type = mimeType(resolver, uri, payload.mimeType);
                            try (InputStream input = resolver.openInputStream(uri)) {
                                if (input == null) {
                                    throw new IOException("发送应用提供的附件无法读取");
                                }
                                Attachment attachment = AttachmentFiles.save(context, input, name, type, remaining);
                                attachments.add(attachment);
                                remaining -= attachment.fileSize;
                            }
                        }
                        Capsule capsule = new Capsule();
                        capsule.id = capsuleId;
                        capsule.content = payload.text;
                        capsule.title = payload.title;
                        if (capsule.title.isEmpty() && capsule.content.isEmpty()) {
                            capsule.title = attachments.get(0).fileName;
                        }
                        repository.saveWithAttachments(capsule, attachments);
                    }
                } catch (IOException | RuntimeException e) {
                    for (Attachment attachment : attachments) {
                        AttachmentFiles.delete(context, attachment);
                    }
                    String message = e instanceof IOException && e.getMessage() != null ? e.getMessage()
                            : "无法保存分享内容，请重新分享";
                    result.postValue(new SaveResult(false, message));
                    return;
                }
                result.postValue(new SaveResult(true, ""));
            });
        }
    }

    private static final class SaveResult {
        final boolean success;
        final String message;

        SaveResult(boolean success, String message) {
            this.success = success;
            this.message = message;
        }
    }
}

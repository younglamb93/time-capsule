package com.ideacapsule.app.speech;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.inputmethod.InputMethodManager;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textview.MaterialTextView;
import com.ideacapsule.app.IdeaCapsuleApp;
import com.ideacapsule.app.R;
import com.ideacapsule.app.data.entity.Attachment;
import com.ideacapsule.app.data.entity.Capsule;
import com.ideacapsule.app.data.repository.CapsuleRepository;
import com.ideacapsule.app.sharing.AttachmentFiles;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.Collections;
import java.util.Locale;

public final class SpeechActivity extends AppCompatActivity {
    private static final int MICROPHONE_PERMISSION = 61;
    private static final String STATE_TRANSCRIPT = "transcript";
    private static final String STATE_RECORDING = "recording";
    private static final String STATE_SAVING = "saving";
    private static final String STATE_PENDING = "pending";
    private static final String STATE_PERMISSION_DIALOG = "permission_dialog";

    private enum State { IDLE, CHECKING, LISTENING, FINISHING, RECORDING, SAVING }
    private enum Capture { DICTATION, RECORDING }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable recordingLimit = this::finishRecording;
    private final LocalAudioRecorder audioRecorder = new LocalAudioRecorder();
    private OfflineSpeechEngine speech;
    private CapsuleRepository repository;
    private TextInputEditText text;
    private MaterialTextView status;
    private MaterialButton dictate;
    private MaterialButton record;
    private MaterialButton cancel;
    private MaterialButton save;
    private State state = State.IDLE;
    private Capture pendingCapture;
    private boolean permissionDialog;
    private boolean resumed;
    private File readyRecording;
    private String textBeforeDictation = "";

    public static void open(Context context) {
        Intent intent = new Intent(context, SpeechActivity.class);
        if (!(context instanceof Activity)) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        context.startActivity(intent);
    }

    @Override
    protected void onCreate(Bundle instanceState) {
        super.onCreate(instanceState);
        if (instanceState != null && instanceState.getBoolean(STATE_SAVING)) {
            // The original worker owns the file and the in-flight transaction.
            finish();
            return;
        }
        setFinishOnTouchOutside(false);
        setContentView(R.layout.activity_speech);
        speech = new OnDeviceSpeechEngine(this);
        repository = IdeaCapsuleApp.repository(this);
        text = findViewById(R.id.speech_text);
        status = findViewById(R.id.speech_status);
        dictate = findViewById(R.id.speech_dictate);
        record = findViewById(R.id.speech_record);
        cancel = findViewById(R.id.speech_cancel);
        save = findViewById(R.id.speech_save);
        findViewById(R.id.speech_content).requestFocus();

        dictate.setOnClickListener(view -> {
            if (state == State.LISTENING) {
                speech.stop();
            } else if (state == State.CHECKING) {
                speech.close();
                show(State.IDLE, R.string.speech_stopped);
            } else {
                requestCapture(Capture.DICTATION);
            }
        });
        record.setOnClickListener(view -> {
            if (state == State.RECORDING) {
                finishRecording();
            } else if (readyRecording != null) {
                discardRecording();
                show(State.IDLE, R.string.speech_recording_discarded);
            } else {
                requestCapture(Capture.RECORDING);
            }
        });
        cancel.setOnClickListener(view -> finish());
        save.setOnClickListener(view -> saveCapsule());
        text.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence value, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence value, int start, int before, int count) {
                updateSaveButton();
            }

            @Override
            public void afterTextChanged(Editable editable) {}
        });

        if (instanceState == null) {
            pendingCapture = Capture.DICTATION;
        } else {
            text.setText(instanceState.getString(STATE_TRANSCRIPT, ""));
            String file = instanceState.getString(STATE_RECORDING, "");
            if (file.startsWith("speech-") && file.endsWith(".m4a") && new File(file).getName().equals(file)) {
                File previous = new File(getCacheDir(), file);
                if (previous.isFile() && previous.length() > 0) {
                    readyRecording = previous;
                }
            }
            String pending = instanceState.getString(STATE_PENDING);
            pendingCapture = pending == null ? null : Capture.valueOf(pending);
            permissionDialog = instanceState.getBoolean(STATE_PERMISSION_DIALOG);
        }
        show(State.IDLE, readyRecording == null ? R.string.speech_intro : R.string.speech_recording_ready);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        if (text != null) {
            text.post(this::startPendingCapture);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && text != null) {
            startPendingCapture();
        }
    }

    private void requestCapture(Capture mode) {
        pendingCapture = mode;
        startPendingCapture();
    }

    private void startPendingCapture() {
        if (!resumed || !hasWindowFocus() || permissionDialog || pendingCapture == null
                || state != State.IDLE || isFinishing()) {
            return;
        }
        if (pendingCapture == Capture.DICTATION && !speech.isAvailable()) {
            pendingCapture = null;
            show(State.IDLE, R.string.speech_no_service);
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permissionDialog = true;
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, MICROPHONE_PERMISSION);
            return;
        }
        Capture mode = pendingCapture;
        pendingCapture = null;
        InputMethodManager input = getSystemService(InputMethodManager.class);
        if (input != null) {
            input.hideSoftInputFromWindow(text.getWindowToken(), 0);
        }
        if (mode == Capture.DICTATION) {
            startDictation();
        } else {
            startRecording();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
            @NonNull int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode != MICROPHONE_PERMISSION || text == null || isFinishing()) {
            return;
        }
        permissionDialog = false;
        if (results.length == 0 || results[0] != PackageManager.PERMISSION_GRANTED) {
            pendingCapture = null;
            show(State.IDLE, R.string.speech_permission_denied);
        } else {
            text.post(this::startPendingCapture);
        }
    }

    private void startDictation() {
        textBeforeDictation = transcript();
        show(State.CHECKING, R.string.speech_checking);
        speech.start(Locale.SIMPLIFIED_CHINESE, new OfflineSpeechEngine.Listener() {
            @Override
            public void onListening() {
                show(State.LISTENING, R.string.speech_listening);
            }

            @Override
            public void onPartial(String partial) {
                writeTranscript(partial);
            }

            @Override
            public void onFinishing() {
                show(State.FINISHING, R.string.speech_finishing);
            }

            @Override
            public void onResult(String result) {
                if (!result.trim().isEmpty()) {
                    writeTranscript(result);
                    show(State.IDLE, R.string.speech_result_ready);
                } else {
                    show(State.IDLE, R.string.speech_no_match);
                }
            }

            @Override
            public void onFailure(String message) {
                show(State.IDLE, message);
            }
        });
    }

    private void writeTranscript(String result) {
        String prefix = textBeforeDictation.trim();
        text.setText(prefix.isEmpty() ? result : prefix + "\n" + result);
        text.setSelection(text.length());
    }

    private void startRecording() {
        try {
            audioRecorder.start(this, () -> {
                handler.removeCallbacks(recordingLimit);
                show(State.IDLE, R.string.speech_recording_error);
            });
            handler.postDelayed(recordingLimit, 300_000);
            show(State.RECORDING, R.string.speech_recording);
        } catch (IOException | RuntimeException exception) {
            show(State.IDLE, R.string.speech_recording_error);
        }
    }

    private void finishRecording() {
        handler.removeCallbacks(recordingLimit);
        readyRecording = audioRecorder.finish();
        show(State.IDLE, readyRecording == null
                ? R.string.speech_recording_error : R.string.speech_recording_ready);
    }

    private String transcript() {
        Editable value = text.getText();
        return value == null ? "" : value.toString();
    }

    private void show(State next, int message) {
        show(next, getString(message));
    }

    private void show(State next, String message) {
        state = next;
        status.setText(message);
        text.setEnabled(state == State.IDLE);
        dictate.setEnabled(state == State.IDLE || state == State.LISTENING || state == State.CHECKING);
        dictate.setText(switch (state) {
            case LISTENING -> R.string.speech_stop;
            case CHECKING -> R.string.speech_stop_check;
            default -> R.string.speech_dictate;
        });
        record.setEnabled(state == State.IDLE || state == State.RECORDING);
        record.setText(state == State.RECORDING ? R.string.speech_stop_recording
                : readyRecording != null ? R.string.speech_discard_recording : R.string.speech_record);
        cancel.setEnabled(state != State.SAVING);
        updateSaveButton();
    }

    private void updateSaveButton() {
        save.setEnabled(state == State.IDLE && (readyRecording != null || !transcript().trim().isEmpty()));
    }

    private void saveCapsule() {
        if (state != State.IDLE) {
            return;
        }
        String content = transcript().trim();
        File source = readyRecording;
        if (content.isEmpty() && source == null) {
            return;
        }
        show(State.SAVING, R.string.speech_saving);
        Context application = getApplicationContext();
        String attachmentName = getString(R.string.speech_audio_filename);
        String defaultTitle = getString(R.string.speech_audio_title);
        repository.executor().execute(() -> {
            Attachment attachment = null;
            try {
                Capsule capsule = new Capsule();
                capsule.content = content;
                if (source == null) {
                    repository.save(capsule);
                } else {
                    try (FileInputStream input = new FileInputStream(source)) {
                        attachment = AttachmentFiles.save(application, input, attachmentName, "audio/mp4");
                    }
                    if (content.isEmpty()) {
                        capsule.title = defaultTitle;
                    }
                    repository.saveWithAttachments(capsule, Collections.singletonList(attachment));
                    source.delete();
                }
            } catch (IOException | RuntimeException exception) {
                if (attachment != null) {
                    AttachmentFiles.delete(application, attachment);
                }
                runOnUiThread(() -> {
                    if (!isDestroyed() && !isFinishing()) {
                        show(State.IDLE, R.string.speech_save_error);
                    } else if (source != null) {
                        source.delete();
                    }
                });
                return;
            }
            runOnUiThread(() -> {
                Toast.makeText(application, R.string.speech_saved, Toast.LENGTH_SHORT).show();
                if (!isDestroyed()) {
                    readyRecording = null;
                    finish();
                }
            });
        });
    }

    @Override
    protected void onPause() {
        resumed = false;
        if (speech != null) {
            if (state == State.RECORDING) {
                finishRecording();
            } else if (state == State.LISTENING || state == State.FINISHING || state == State.CHECKING) {
                speech.close();
                show(State.IDLE, R.string.speech_stopped);
            }
        }
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle destination) {
        if (text != null) {
            destination.putString(STATE_TRANSCRIPT, transcript());
        }
        if (readyRecording != null) {
            destination.putString(STATE_RECORDING, readyRecording.getName());
        }
        if (pendingCapture != null) {
            destination.putString(STATE_PENDING, pendingCapture.name());
        }
        destination.putBoolean(STATE_PERMISSION_DIALOG, permissionDialog);
        destination.putBoolean(STATE_SAVING, state == State.SAVING);
        super.onSaveInstanceState(destination);
    }

    private void discardRecording() {
        if (readyRecording != null) {
            readyRecording.delete();
            readyRecording = null;
        }
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        audioRecorder.close();
        if (speech != null) {
            speech.close();
        }
        if (!isChangingConfigurations() && state != State.SAVING) {
            discardRecording();
        }
        super.onDestroy();
    }
}

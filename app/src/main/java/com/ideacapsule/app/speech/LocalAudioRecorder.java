package com.ideacapsule.app.speech;

import android.content.Context;
import android.media.MediaRecorder;
import android.os.Build;

import java.io.File;
import java.io.IOException;

final class LocalAudioRecorder implements AutoCloseable {
    private MediaRecorder recorder;
    private File output;

    @SuppressWarnings("deprecation")
    void start(Context context, Runnable onError) throws IOException {
        close();
        output = File.createTempFile("speech-", ".m4a", context.getCacheDir());
        try {
            recorder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                    ? new MediaRecorder(context) : new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioChannels(1);
            recorder.setAudioEncodingBitRate(64_000);
            recorder.setMaxDuration(310_000);
            recorder.setOutputFile(output);
            recorder.setOnErrorListener((source, error, extra) -> {
                if (recorder == source) {
                    close();
                    onError.run();
                }
            });
            recorder.prepare();
            recorder.start();
        } catch (IOException | RuntimeException exception) {
            close();
            throw exception;
        }
    }

    File finish() {
        if (recorder == null) {
            return null;
        }
        File completed = output;
        try {
            recorder.stop();
            if (completed.length() > 0) {
                output = null;
                return completed;
            }
        } catch (RuntimeException exception) {
            // Very short recordings can end before the encoder writes a valid file.
        } finally {
            close();
        }
        return null;
    }

    @Override
    public void close() {
        MediaRecorder active = recorder;
        File discard = output;
        recorder = null;
        output = null;
        try {
            if (active != null) {
                active.release();
            }
        } catch (RuntimeException ignored) {
            // A failed media service must not prevent temporary-file cleanup.
        } finally {
            if (discard != null) {
                discard.delete();
            }
        }
    }
}

package com.ideacapsule.app.speech;

import java.util.Locale;

/** A single-session, network-free speech recognizer. Calls and callbacks use the main thread. */
public interface OfflineSpeechEngine extends AutoCloseable {
    interface Listener {
        void onListening();
        void onPartial(String text);
        void onFinishing();
        void onResult(String text);
        void onFailure(String message);
    }

    boolean isAvailable();

    void start(Locale language, Listener listener);

    void stop();

    /** Cancel pending work and release all microphone and model resources. */
    @Override
    void close();
}
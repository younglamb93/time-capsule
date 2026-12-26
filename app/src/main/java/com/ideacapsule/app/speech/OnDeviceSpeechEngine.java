package com.ideacapsule.app.speech;

import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognitionSupport;
import android.speech.RecognitionSupportCallback;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import androidx.annotation.RequiresApi;

import com.ideacapsule.app.R;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class OnDeviceSpeechEngine implements OfflineSpeechEngine {
    private final Context context;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private SpeechRecognizer recognizer;
    private Listener listener;
    private boolean querying;
    private boolean listening;
    private boolean finishing;

    OnDeviceSpeechEngine(Context context) {
        this.context = context.getApplicationContext();
    }

    @Override
    public boolean isAvailable() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return false;
        }
        try {
            return SpeechRecognizer.isOnDeviceRecognitionAvailable(context);
        } catch (RuntimeException exception) {
            return false;
        }
    }

    @Override
    public void start(Locale language, Listener resultListener) {
        close();
        listener = resultListener;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !isAvailable()) {
            fail(R.string.speech_no_service);
            return;
        }
        String requestedTag = language.toLanguageTag();
        Intent request = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, requestedTag)
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        try {
            SpeechRecognizer engine = SpeechRecognizer.createOnDeviceSpeechRecognizer(context);
            recognizer = engine;
            engine.setRecognitionListener(recognitionEvents(engine));
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                checkInstalledModel(engine, request, requestedTag);
            } else {
                startListening(engine, request);
            }
        } catch (RuntimeException exception) {
            fail(R.string.speech_unavailable);
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private void checkInstalledModel(SpeechRecognizer engine, Intent request, String requestedTag) {
        querying = true;
        // Some manufacturer services omit the support callback. The recognizer still stays on-device.
        timeout(() -> startListening(engine, request), 3500);
        engine.checkRecognitionSupport(request, context.getMainExecutor(), new RecognitionSupportCallback() {
            @Override
            public void onSupportResult(RecognitionSupport support) {
                if (recognizer != engine || !querying) {
                    return;
                }
                String installed = installedLanguage(support.getInstalledOnDeviceLanguages(), requestedTag);
                if (installed == null) {
                    fail(R.string.speech_model_missing);
                    return;
                }
                request.putExtra(RecognizerIntent.EXTRA_LANGUAGE, installed);
                startListening(engine, request);
            }

            @Override
            public void onError(int error) {
                if (recognizer == engine && querying) {
                    if (error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED
                            || error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE) {
                        fail(R.string.speech_model_missing);
                    } else {
                        startListening(engine, request);
                    }
                }
            }
        });
    }

    static String installedLanguage(List<String> availableTags, String requestedTag) {
        Locale preferred = Locale.forLanguageTag(requestedTag);
        String best = null;
        int bestScore = 0;
        for (String rawTag : availableTags) {
            Locale candidate = Locale.forLanguageTag(rawTag.replace('_', '-'));
            if (candidate.equals(preferred)) {
                return candidate.toLanguageTag();
            }
            boolean mandarin = preferred.getLanguage().equals("zh")
                    && ("zh".equals(candidate.getLanguage()) || "cmn".equals(candidate.getLanguage()));
            if (!candidate.getLanguage().equals(preferred.getLanguage()) && !mandarin) {
                continue;
            }
            int score = 1;
            if (candidate.getCountry().equals(preferred.getCountry())) {
                score += 3;
            }
            if (!candidate.getScript().isEmpty()
                    && (candidate.getScript().equals(preferred.getScript())
                    || (mandarin && "Hans".equals(candidate.getScript())))) {
                score += 2;
            }
            if (score > bestScore) {
                best = candidate.toLanguageTag();
                bestScore = score;
            }
        }
        return best;
    }

    private void startListening(SpeechRecognizer engine, Intent request) {
        if (recognizer != engine) {
            return;
        }
        querying = false;
        timeout(() -> fail(R.string.speech_unavailable), 9000);
        try {
            engine.startListening(request);
        } catch (RuntimeException exception) {
            fail(R.string.speech_unavailable);
        }
    }

    private RecognitionListener recognitionEvents(SpeechRecognizer engine) {
        return new RecognitionListener() {
            @Override
            public void onReadyForSpeech(Bundle params) {
                ready(engine);
            }

            @Override
            public void onBeginningOfSpeech() {
                ready(engine);
            }

            @Override
            public void onRmsChanged(float rmsdB) {}

            @Override
            public void onBufferReceived(byte[] buffer) {}

            @Override
            public void onEndOfSpeech() {
                if (recognizer == engine) {
                    awaitResult();
                }
            }

            @Override
            public void onError(int error) {
                if (recognizer == engine) {
                    fail(switch (error) {
                        case SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
                             SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> R.string.speech_model_missing;
                        case SpeechRecognizer.ERROR_NO_MATCH,
                             SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> R.string.speech_no_match;
                        case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> R.string.speech_permission_denied;
                        default -> R.string.speech_unavailable;
                    });
                }
            }

            @Override
            public void onResults(Bundle results) {
                if (recognizer == engine) {
                    String result = firstResult(results);
                    Listener resultListener = listener;
                    close();
                    resultListener.onResult(result);
                }
            }

            @Override
            public void onPartialResults(Bundle partialResults) {
                if (recognizer == engine) {
                    String partial = firstResult(partialResults);
                    if (!partial.trim().isEmpty()) {
                        ready(engine);
                        listener.onPartial(partial);
                    }
                }
            }

            @Override
            public void onEvent(int eventType, Bundle params) {}
        };
    }

    private void ready(SpeechRecognizer engine) {
        if (recognizer == engine && !listening && !finishing) {
            listening = true;
            timeout(this::stop, 60_000);
            listener.onListening();
        }
    }

    @Override
    public void stop() {
        if (recognizer == null || querying || finishing) {
            return;
        }
        awaitResult();
        try {
            recognizer.stopListening();
        } catch (RuntimeException exception) {
            fail(R.string.speech_unavailable);
        }
    }

    private void awaitResult() {
        if (!finishing) {
            finishing = true;
            timeout(() -> fail(R.string.speech_result_timeout), 8000);
            listener.onFinishing();
        }
    }

    private void timeout(Runnable callback, long delayMillis) {
        handler.removeCallbacksAndMessages(null);
        handler.postDelayed(callback, delayMillis);
    }

    private static String firstResult(Bundle result) {
        if (result == null) {
            return "";
        }
        ArrayList<String> text = result.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        return text == null || text.isEmpty() || text.get(0) == null ? "" : text.get(0);
    }

    private void fail(int message) {
        Listener resultListener = listener;
        close();
        if (resultListener != null) {
            resultListener.onFailure(context.getString(message));
        }
    }

    @Override
    public void close() {
        handler.removeCallbacksAndMessages(null);
        SpeechRecognizer engine = recognizer;
        recognizer = null;
        listener = null;
        querying = false;
        listening = false;
        finishing = false;
        if (engine != null) {
            try {
                engine.cancel();
            } catch (RuntimeException ignored) {
                // A disconnected vendor service can reject cancellation.
            }
            try {
                engine.destroy();
            } catch (RuntimeException ignored) {
                // The engine is already detached from our session.
            }
        }
    }
}

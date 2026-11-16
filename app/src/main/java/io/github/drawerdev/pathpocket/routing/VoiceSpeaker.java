// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.routing;

import android.content.Context;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.speech.tts.TextToSpeech;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.drawerdev.pathpocket.compat.Api21Tts;
import io.github.drawerdev.pathpocket.compat.ApiCompat;

public final class VoiceSpeaker implements TextToSpeech.OnInitListener {
    private final AtomicInteger utteranceSeq = new AtomicInteger(0);
    private TextToSpeech tts;
    private ToneGenerator toneGenerator;
    private boolean ready;
    private boolean shutdownRequested;
    private boolean japaneseVoiceActive;
    private String pendingText;

    public VoiceSpeaker(Context context) {
        japaneseVoiceActive = "ja".equals(Locale.getDefault().getLanguage());
        try {
            tts = new TextToSpeech(context.getApplicationContext(), this);
        } catch (Throwable ignored) {
            tts = null;
            ready = false;
        }
    }

    @Override
    public synchronized void onInit(int status) {
        if (shutdownRequested || tts == null) {
            ready = false;
            pendingText = null;
            return;
        }
        if (status == TextToSpeech.SUCCESS) {
            try {
                if (ApiCompat.isAtLeast(21)) {
                    Api21Tts.configureNavigationAudio(tts);
                }
                Locale def = Locale.getDefault();
                int res = tts.setLanguage(def);
                boolean ok = res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED;
                if (ok) {
                    japaneseVoiceActive = "ja".equals(def.getLanguage());
                    ready = true;
                } else {
                    res = tts.setLanguage(Locale.US);
                    ok = res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED;
                    if (ok) {
                        japaneseVoiceActive = false;
                    }
                    ready = ok;
                }
            } catch (Throwable ignored) {
                ready = false;
            }
        } else {
            ready = false;
        }
        String queued = pendingText;
        pendingText = null;
        if (queued != null && !queued.isEmpty()) {
            speakLocked(queued);
        }
    }

    public synchronized boolean isJapaneseVoiceUsed() {
        return japaneseVoiceActive;
    }

    public synchronized void speak(String text) {
        if (shutdownRequested || text == null || text.length() == 0) {
            return;
        }
        if (!ready && tts != null) {
            // Queue the latest navigation cue while TTS engine initializes asynchronously.
            pendingText = text;
            return;
        }
        speakLocked(text);
    }

    @SuppressWarnings("deprecation")
    private void speakLocked(String text) {
        if (ready && tts != null) {
            try {
                if (ApiCompat.isAtLeast(21)) {
                    Api21Tts.speakFlush(tts, text, "pp_nav_" + utteranceSeq.incrementAndGet());
                } else {
                    tts.speak(text, TextToSpeech.QUEUE_FLUSH, null);
                }
                return;
            } catch (Throwable ignored) {
            }
        }
        playFallbackBeepLocked();
    }

    private void playFallbackBeepLocked() {
        try {
            if (toneGenerator == null) {
                toneGenerator = new ToneGenerator(AudioManager.STREAM_NOTIFICATION, 60);
            }
            toneGenerator.startTone(ToneGenerator.TONE_PROP_BEEP, 120);
        } catch (Throwable ignored) {
        }
    }

    /** Stops what is being said now and drops anything waiting to be said. */
    public synchronized void stop() {
        pendingText = null;
        if (tts != null) {
            try {
                tts.stop();
            } catch (Throwable ignored) {
            }
        }
    }

    public synchronized void shutdown() {
        shutdownRequested = true;
        ready = false;
        pendingText = null;
        if (tts != null) {
            try {
                tts.stop();
                tts.shutdown();
            } catch (Throwable ignored) {
            }
            tts = null;
        }
        if (toneGenerator != null) {
            try {
                toneGenerator.release();
            } catch (Throwable ignored) {
            }
            toneGenerator = null;
        }
    }
}

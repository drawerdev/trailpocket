// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.compat;

import android.annotation.TargetApi;
import android.media.AudioAttributes;
import android.os.Build;
import android.speech.tts.TextToSpeech;

@TargetApi(Build.VERSION_CODES.LOLLIPOP)
public final class Api21Tts {
    private Api21Tts() {
    }

    public static void configureNavigationAudio(TextToSpeech tts) {
        if (tts == null) {
            return;
        }
        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build();
        tts.setAudioAttributes(attrs);
    }

    public static int speakFlush(TextToSpeech tts, String text, String utteranceId) {
        if (tts == null) {
            return TextToSpeech.ERROR;
        }
        return tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId);
    }
}

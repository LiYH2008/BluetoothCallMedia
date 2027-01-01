package io.github.liyh2008.btcallmedia;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;

final class Diagnostics {
    static final String PACKAGE = "io.github.liyh2008.btcallmedia";
    static final String REQUEST = PACKAGE + ".REQUEST_DIAGNOSTICS";
    static final String RESPONSE = PACKAGE + ".DIAGNOSTICS_RESULT";
    static final String PERMISSION = PACKAGE + ".permission.DIAGNOSTICS";
    static final String SYSTEM_PERMISSION = "android.permission.DUMP";
    static final String TOKEN = "token";
    static final String PRESERVED = "preserved";
    static final String VOICE_UNCERTAIN = "voice_uncertain";
    static final String VOICE_NOT_HEADSET = "voice_not_headset";
    static final String ADDRESS_UNAVAILABLE = "address_unavailable";
    static final String MEDIA_UNCERTAIN = "media_uncertain";
    static final String DIFFERENT_DEVICE = "different_device";
    static final String PROFILE_MISMATCH = "profile_mismatch";
    static final String ROUTE_ERROR = "route_error";

    volatile boolean muteInstalled;
    volatile boolean duckInstalled;
    private volatile Event lastMute;
    private volatile Event lastDuck;
    private boolean registered;

    synchronized void register(Context context) {
        if (registered) return;
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent request) {
                if (!REQUEST.equals(request.getAction())) return;
                Intent response = new Intent(RESPONSE).setPackage(PACKAGE)
                        .putExtra(TOKEN, request.getLongExtra(TOKEN, 0))
                        .putExtra("muteInstalled", muteInstalled)
                        .putExtra("duckInstalled", duckInstalled);
                addEvent(response, "mute", lastMute);
                addEvent(response, "duck", lastDuck);
                context.sendBroadcast(response, PERMISSION);
            }
        };
        IntentFilter filter = new IntentFilter(REQUEST);
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(receiver, filter, PERMISSION, null, Context.RECEIVER_EXPORTED);
        } else {
            context.registerReceiver(receiver, filter, PERMISSION, null);
        }
        registered = true;
    }

    void record(boolean duck, int voiceType, int mediaType, String reason) {
        Event event = new Event(voiceType, mediaType, reason);
        if (duck) lastDuck = event;
        else lastMute = event;
    }

    private static void addEvent(Intent intent, String key, Event event) {
        if (event == null) return;
        intent.putExtra(key + "Voice", event.voiceType);
        intent.putExtra(key + "Media", event.mediaType);
        intent.putExtra(key + "Reason", event.reason);
    }

    private static final class Event {
        final int voiceType;
        final int mediaType;
        final String reason;

        Event(int voiceType, int mediaType, String reason) {
            this.voiceType = voiceType;
            this.mediaType = mediaType;
            this.reason = reason;
        }
    }
}

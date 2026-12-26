package io.github.liyh2008.btcallmedia;

import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.os.Build;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public final class CallMediaHook implements IXposedHookLoadPackage {
    private static final String TAG = "[BluetoothCallMedia] ";
    private static final String AUDIO_SERVER = "com.android.server.audio.";
    private static final AudioAttributes VOICE = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();

    private final AtomicBoolean loggedRouteError = new AtomicBoolean();
    private final AtomicBoolean loggedMute = new AtomicBoolean();
    private final AtomicBoolean loggedDuck = new AtomicBoolean();

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam pkg) {
        if (Build.VERSION.SDK_INT < 31 || !"android".equals(pkg.packageName)
                || !("android".equals(pkg.processName) || "system_server".equals(pkg.processName))) {
            return;
        }
        try {
            Class<?> monitor = Class.forName(AUDIO_SERVER + "PlaybackActivityMonitor",
                    false, pkg.classLoader);
            Class<?> audioSystem = Class.forName("android.media.AudioSystem", false, null);
            Method getRoutes;
            try {
                getRoutes = method(audioSystem, "getDevicesForAttributes",
                        AudioAttributes.class, boolean.class);
            } catch (NoSuchMethodException oldSignature) {
                getRoutes = method(audioSystem, "getDevicesForAttributes", AudioAttributes.class);
            }
            Class<?> deviceAttributes = Class.forName("android.media.AudioDeviceAttributes", false, null);
            RouteLookup routes = new RouteLookup(getRoutes, deviceAttributes);
            installMuteHook(monitor, routes);
            installDuckHook(monitor, pkg.classLoader, routes);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            XposedBridge.log(TAG + "Audio routing hooks unavailable: " + error.getClass().getSimpleName());
        }
    }

    private void installMuteHook(Class<?> monitor, RouteLookup routes) {
        try {
            Method mute = method(monitor, "mutePlayersForCall", int[].class);
            if (mute.getReturnType() != void.class) return;
            XposedBridge.hookMethod(mute, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (!(param.args[0] instanceof int[])) return;
                    int[] usages = (int[]) param.args[0];
                    int[] filtered = new int[usages.length];
                    int kept = 0;
                    for (int usage : usages) {
                        if (!isMedia(usage) || !routes.sharedHeadset(
                                new AudioAttributes.Builder().setUsage(usage).build())) {
                            filtered[kept++] = usage;
                        }
                    }
                    if (kept != usages.length) {
                        param.args[0] = Arrays.copyOf(filtered, kept);
                        logOnce(loggedMute, "Preserved media volume during Bluetooth call mute.");
                    }
                }
            });
            XposedBridge.log(TAG + "Call-mute hook installed.");
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            XposedBridge.log(TAG + "Call-mute hook unavailable: " + error.getClass().getSimpleName());
        }
    }

    private void installDuckHook(Class<?> monitor, ClassLoader loader, RouteLookup routes) {
        try {
            Class<?> requester = Class.forName(AUDIO_SERVER + "FocusRequester", false, loader);
            Method attributes = method(requester, "getAudioAttributes");
            Method duck = method(monitor, "duckPlayers", requester, requester, boolean.class);
            if (duck.getReturnType() != boolean.class) return;
            XposedBridge.hookMethod(duck, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.args[0] == null || param.args[1] == null) return;
                    try {
                        AudioAttributes winner = (AudioAttributes) attributes.invoke(param.args[0]);
                        AudioAttributes loser = (AudioAttributes) attributes.invoke(param.args[1]);
                        if (winner == null || loser == null
                                || winner.getUsage() != AudioAttributes.USAGE_VOICE_COMMUNICATION
                                || !isMedia(loser.getUsage()) || !routes.sharedHeadset(loser)) {
                            return;
                        }
                        // Report handled so Android does not ask the app to apply the same duck.
                        param.setResult(true);
                        logOnce(loggedDuck, "Preserved media volume during Bluetooth voice ducking.");
                    } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
                        logOnce(loggedRouteError, "Audio state unavailable. Using system behavior.");
                    }
                }
            });
            XposedBridge.log(TAG + "Voice-duck hook installed.");
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            XposedBridge.log(TAG + "Voice-duck hook unavailable: " + error.getClass().getSimpleName());
        }
    }

    private static Method method(Class<?> type, String name, Class<?>... arguments)
            throws NoSuchMethodException {
        Method found = type.getDeclaredMethod(name, arguments);
        found.setAccessible(true);
        return found;
    }

    private static boolean isMedia(int usage) {
        return usage == AudioAttributes.USAGE_MEDIA || usage == AudioAttributes.USAGE_GAME;
    }

    private static void logOnce(AtomicBoolean logged, String message) {
        if (logged.compareAndSet(false, true)) XposedBridge.log(TAG + message);
    }

    private final class RouteLookup {
        private final Method getRoutes;
        private final Class<?> deviceAttributes;
        private final Method getRole;
        private final Method getType;
        private final Method getAddress;
        private final int outputRole;

        RouteLookup(Method getRoutes, Class<?> deviceAttributes) throws ReflectiveOperationException {
            this.getRoutes = getRoutes;
            this.deviceAttributes = deviceAttributes;
            getRole = method(deviceAttributes, "getRole");
            getType = method(deviceAttributes, "getType");
            getAddress = method(deviceAttributes, "getAddress");
            outputRole = deviceAttributes.getField("ROLE_OUTPUT").getInt(null);
        }

        boolean sharedHeadset(AudioAttributes mediaAttributes) {
            try {
                Object voice = singleOutput(VOICE);
                if (voice == null) return false;
                int voiceType = (Integer) getType.invoke(voice);
                if (voiceType != AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                        && voiceType != AudioDeviceInfo.TYPE_BLE_HEADSET) {
                    return false;
                }
                String address = (String) getAddress.invoke(voice);
                if (address == null || address.isEmpty() || "00:00:00:00:00:00".equals(address)) return false;
                Object media = singleOutput(mediaAttributes);
                if (media == null || !address.equalsIgnoreCase((String) getAddress.invoke(media))) return false;
                int mediaType = (Integer) getType.invoke(media);
                return mediaType == voiceType || (voiceType == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                        && mediaType == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP);
            } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
                logOnce(loggedRouteError, "Audio state unavailable. Using system behavior.");
                return false;
            }
        }

        private Object singleOutput(AudioAttributes attributes) throws ReflectiveOperationException {
            // Query native policy directly. The Java audio broker has its own routing locks.
            Object result = getRoutes.getParameterCount() == 1
                    ? getRoutes.invoke(null, attributes) : getRoutes.invoke(null, attributes, false);
            if (!(result instanceof List<?>)) return null;
            List<?> devices = (List<?>) result;
            if (devices.size() != 1) return null;
            Object device = devices.get(0);
            return deviceAttributes.isInstance(device) && (Integer) getRole.invoke(device) == outputRole
                    ? device : null;
        }
    }
}

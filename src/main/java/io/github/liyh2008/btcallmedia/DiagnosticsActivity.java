package io.github.liyh2008.btcallmedia;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioDeviceInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.security.SecureRandom;

public final class DiagnosticsActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SecureRandom random = new SecureRandom();
    private final Runnable timeout = () -> showReport(
            "未收到系统框架回应。请确认模块已启用、勾选系统框架并重启，再刷新。"
            + "\n若问题持续，请查看 LSPosed 的 BluetoothCallMedia 日志。");
    private long token;
    private TextView report;
    private Button copy;
    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (!Diagnostics.RESPONSE.equals(intent.getAction())
                    || token == 0 || token != intent.getLongExtra(Diagnostics.TOKEN, 0)) return;
            showReport("系统框架已回应"
                    + "\n通话静音挂钩：" + status(intent, "muteInstalled")
                    + "\n媒体压低挂钩：" + status(intent, "duckInstalled")
                    + "\n\n最近一次通话静音判定\n" + event(intent, "mute")
                    + "\n\n最近一次媒体压低判定\n" + event(intent, "duck"));
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setTitle("蓝牙通话媒体诊断");
        ScrollView scroll = new ScrollView(this);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(20 * getResources().getDisplayMetrics().density);
        layout.setPadding(padding, padding, padding, padding);
        scroll.addView(layout);
        setContentView(scroll);

        TextView instructions = new TextView(this);
        instructions.setText("连接耳机，播放媒体并发起通话，然后刷新。路由来自最近一次系统音频策略判定。");
        layout.addView(instructions);
        Button refresh = new Button(this);
        refresh.setText("刷新诊断");
        refresh.setOnClickListener(view -> refresh());
        layout.addView(refresh);
        copy = new Button(this);
        copy.setText("复制诊断报告");
        copy.setOnClickListener(view -> {
            ClipboardManager clipboard = getSystemService(ClipboardManager.class);
            clipboard.setPrimaryClip(ClipData.newPlainText("BluetoothCallMedia", report.getText()));
            if (Build.VERSION.SDK_INT < 33) {
                Toast.makeText(this, "已复制诊断报告", Toast.LENGTH_SHORT).show();
            }
        });
        layout.addView(copy);
        report = new TextView(this);
        report.setTextSize(16);
        report.setTextIsSelectable(true);
        layout.addView(report);
    }

    @Override
    protected void onStart() {
        super.onStart();
        IntentFilter filter = new IntentFilter(Diagnostics.RESPONSE);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, filter, Diagnostics.SYSTEM_PERMISSION, null, RECEIVER_EXPORTED);
        } else {
            registerReceiver(receiver, filter, Diagnostics.SYSTEM_PERMISSION, null);
        }
        refresh();
    }

    @Override
    protected void onStop() {
        token = 0;
        handler.removeCallbacks(timeout);
        unregisterReceiver(receiver);
        super.onStop();
    }

    private void refresh() {
        handler.removeCallbacks(timeout);
        do {
            token = random.nextLong();
        } while (token == 0);
        report.setText("正在请求系统框架诊断…");
        copy.setEnabled(false);
        sendBroadcast(new Intent(Diagnostics.REQUEST).setPackage("android")
                .putExtra(Diagnostics.TOKEN, token));
        handler.postDelayed(timeout, 3000);
    }

    private void showReport(String body) {
        token = 0;
        handler.removeCallbacks(timeout);
        String version = "未知";
        try {
            version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (android.content.pm.PackageManager.NameNotFoundException ignored) { }
        report.setText("BluetoothCallMedia " + version + "\nAndroid " + Build.VERSION.RELEASE
                + " (API " + Build.VERSION.SDK_INT + ")\n\n" + body);
        copy.setEnabled(true);
    }

    private static String status(Intent intent, String key) {
        return intent.getBooleanExtra(key, false) ? "已安装" : "未安装";
    }

    private static String event(Intent intent, String key) {
        String reason = intent.getStringExtra(key + "Reason");
        if (reason == null) return "本次开机尚无对应判定";
        return "通话路由：" + route(intent.getIntExtra(key + "Voice", 0))
                + "\n媒体路由：" + route(intent.getIntExtra(key + "Media", 0))
                + "\n结果：" + decision(reason);
    }

    private static String route(int type) {
        switch (type) {
            case 0: return "未取得单一输出设备";
            case AudioDeviceInfo.TYPE_BLUETOOTH_SCO: return "经典蓝牙通话（SCO）";
            case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP: return "经典蓝牙媒体（A2DP）";
            case AudioDeviceInfo.TYPE_BLE_HEADSET: return "LE Audio 耳机";
            case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER: return "手机扬声器";
            case AudioDeviceInfo.TYPE_BUILTIN_EARPIECE: return "手机听筒";
            default: return "其他设备（类型 " + type + "）";
        }
    }

    private static String decision(String reason) {
        switch (reason) {
            case Diagnostics.PRESERVED: return "已跳过系统静音或压低操作";
            case Diagnostics.VOICE_UNCERTAIN: return "通话路由不明确，沿用系统行为";
            case Diagnostics.VOICE_NOT_HEADSET: return "通话未走支持的蓝牙耳机路由，沿用系统行为";
            case Diagnostics.ADDRESS_UNAVAILABLE: return "无法确认通话设备身份，沿用系统行为";
            case Diagnostics.MEDIA_UNCERTAIN: return "媒体路由不明确，沿用系统行为";
            case Diagnostics.DIFFERENT_DEVICE: return "通话和媒体未确认走同一设备，沿用系统行为";
            case Diagnostics.PROFILE_MISMATCH: return "通话和媒体的蓝牙路由组合不匹配，沿用系统行为";
            default: return "系统路由查询失败，沿用系统行为";
        }
    }
}

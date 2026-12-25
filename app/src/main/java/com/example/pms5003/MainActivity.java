package com.example.pms5003;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Intent;
import android.hardware.usb.*;
import android.os.Build;
import android.os.Bundle;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import com.hoho.android.usbserial.driver.*;
import com.hoho.android.usbserial.util.SerialInputOutputManager;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

public class MainActivity extends Activity {
    private WebView web;
    private UsbSerialPort port;
    private SerialInputOutputManager io;
    private String csv = "";

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        web = new WebView(this);
        web.setFitsSystemWindows(true);
        web.getSettings().setJavaScriptEnabled(true);
        web.addJavascriptInterface(this, "Android");
        web.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView view, String url) { open(); }
        });
        web.loadUrl("file:///android_asset/index.html");
        setContentView(web);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(intent.getAction())) open();
    }

    private void js(String code) {
        runOnUiThread(() -> web.evaluateJavascript(code, null));
    }

    private void status(String text) {
        js("status('" + text + "')");
    }

    @JavascriptInterface public void connect() {
        runOnUiThread(this::open);
    }

    private void open() {
        disconnect();
        UsbManager usb = (UsbManager) getSystemService(USB_SERVICE);
        List<UsbSerialDriver> drivers = UsbSerialProber.getDefaultProber().findAllDrivers(usb);
        if (drivers.isEmpty()) { status("مبدل USB پیدا نشد."); return; }
        UsbDevice device = drivers.get(0).getDevice();
        if (!usb.hasPermission(device)) {
            int flags = Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0;
            Intent intent = new Intent("com.example.pms5003.USB").setPackage(getPackageName());
            usb.requestPermission(device, PendingIntent.getBroadcast(this, 0, intent, flags));
            status("اجازه را تأیید کنید و دوباره دکمه اتصال را بزنید.");
            return;
        }
        try {
            UsbDeviceConnection connection = usb.openDevice(device);
            port = drivers.get(0).getPorts().get(0);
            port.open(connection);
            port.setParameters(9600, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE);
            io = new SerialInputOutputManager(port, new SerialInputOutputManager.Listener() {
                @Override public void onNewData(byte[] data) {
                    int[] values = new int[data.length];
                    for (int i = 0; i < data.length; i++) values[i] = data[i] & 0xFF;
                    js("feed(" + Arrays.toString(values) + ")");
                }
                @Override public void onRunError(Exception e) {
                    status("ارتباط قطع شد.");
                }
            });
            io.start();
            status("متصل شد. منتظر داده...");
        } catch (Exception e) {
            disconnect();
            status("اتصال برقرار نشد.");
        }
    }

    private void disconnect() {
        if (io != null) { io.setListener(null); io.stop(); io = null; }
        if (port != null) {
            try { port.close(); } catch (Exception ignored) { }
            port = null;
        }
    }

    @JavascriptInterface public void saveCsv(String text) {
        csv = text;
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/csv")
                .putExtra(Intent.EXTRA_TITLE, "pms5003_log.csv");
        runOnUiThread(() -> startActivityForResult(intent, 1));
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        if (request != 1 || result != RESULT_OK || data == null) return;
        try (OutputStream out = getContentResolver().openOutputStream(data.getData())) {
            out.write(csv.getBytes(StandardCharsets.UTF_8));
            status("فایل ذخیره شد.");
        } catch (Exception e) {
            status("ذخیره فایل ناموفق بود.");
        }
    }

    @Override protected void onDestroy() {
        disconnect();
        super.onDestroy();
    }
}

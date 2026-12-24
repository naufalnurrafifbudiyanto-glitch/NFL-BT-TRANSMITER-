package com.nfl.bttransmitter;

import android.Manifest;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

public class MainActivity extends Activity {
    private static final int REQ_AUDIO = 10;
    private static final int BG = Color.rgb(10, 16, 28);
    private static final int PANEL = Color.rgb(22, 31, 48);
    private static final int BLUE = Color.rgb(55, 145, 255);
    private static final int CYAN = Color.rgb(65, 220, 205);
    private static final int WHITE = Color.rgb(242, 246, 255);
    private static final int MUTED = Color.rgb(157, 174, 197);

    private TextView usbStatus, btStatus, state, gainValue;
    private SpectrumView spectrumLeft, spectrumRight;
    private SeekBar gainSeek;
    private int gain = 50;
    private boolean receiverRegistered = false;

    private final BroadcastReceiver statusReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (AudioForwardService.ACTION_STATUS.equals(i.getAction())) {
                String message = i.getStringExtra("message");
                if (message != null) setStatus(message);
            } else if (AudioForwardService.ACTION_LEVEL.equals(i.getAction())) {
                int[] bands = i.getIntArrayExtra("bands");
                if (bands != null) {
                    if (spectrumLeft != null) spectrumLeft.setBands(bands);
                    if (spectrumRight != null) spectrumRight.setBands(bands);
                }
            }
        }
    };

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        buildUi();
        refreshDevices();
    }

    @Override protected void onStart() {
        super.onStart();
        if (!receiverRegistered) {
            IntentFilter f = new IntentFilter();
            f.addAction(AudioForwardService.ACTION_STATUS);
            f.addAction(AudioForwardService.ACTION_LEVEL);
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(statusReceiver, f, Context.RECEIVER_NOT_EXPORTED);
            else registerReceiver(statusReceiver, f);
            receiverRegistered = true;
        }
    }

    @Override protected void onStop() {
        if (receiverRegistered) {
            try { unregisterReceiver(statusReceiver); } catch (Exception ignored) {}
            receiverRegistered = false;
        }
        super.onStop();
    }

    @Override protected void onResume() {
        super.onResume();
        if (usbStatus != null) refreshDevices();
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(BG);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(22), dp(20), dp(22), dp(26));
        scroll.addView(root);

        LinearLayout hero = card();
        hero.setGravity(Gravity.CENTER);
        TextView brand = label("N   F   L", 42, WHITE, true);
        brand.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        brand.setLetterSpacing(0.20f);
        brand.setShadowLayer(dp(12), 0, 0, CYAN);
        brand.setGravity(Gravity.CENTER);
        hero.addView(brand);
        TextView title = label("BT TRANSMITTER", 15, CYAN, true);
        title.setLetterSpacing(0.12f);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, dp(2), 0, dp(7));
        hero.addView(title);
        TextView subtitle = label("WIRELESS AUDIO SYSTEM", 10, MUTED, true);
        subtitle.setLetterSpacing(0.18f);
        subtitle.setGravity(Gravity.CENTER);
        hero.addView(subtitle);
        root.addView(hero);

        LinearLayout routeCard = card();
        TextView routeTitle = label("CONNECTION", 12, CYAN, true);
        routeCard.addView(routeTitle);
        usbStatus = label("USB input  •  Checking...", 15, WHITE, false);
        usbStatus.setPadding(0, dp(14), 0, dp(8));
        routeCard.addView(usbStatus);
        btStatus = label("Bluetooth output  •  Checking...", 15, WHITE, false);
        routeCard.addView(btStatus);
        Button refresh = actionButton("REFRESH DEVICES", false);
        refresh.setOnClickListener(v -> refreshDevices());
        LinearLayout.LayoutParams refreshParams = params(-1, 46);
        refreshParams.topMargin = dp(14);
        routeCard.addView(refresh, refreshParams);
        root.addView(routeCard);

        LinearLayout gainCard = card();
        TextView gainTitle = label("INPUT GAIN", 12, CYAN, true);
        gainCard.addView(gainTitle);
        LinearLayout gainRow = new LinearLayout(this);
        gainRow.setGravity(Gravity.CENTER_VERTICAL);
        gainRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView gainDesc = label("Input level", 16, WHITE, true);
        gainRow.addView(gainDesc, new LinearLayout.LayoutParams(0, -2, 1));
        gainValue = label("50%", 18, CYAN, true);
        gainRow.addView(gainValue);
        gainCard.addView(gainRow);
        gainSeek = new SeekBar(this);
        gainSeek.setMax(200);
        gainSeek.setProgress(gain);
        gainSeek.setProgressTintList(android.content.res.ColorStateList.valueOf(BLUE));
        gainSeek.setThumbTintList(android.content.res.ColorStateList.valueOf(CYAN));
        gainSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean user) {
                gain = p;
                gainValue.setText(p + "%");
                if (user) {
                    Intent i = new Intent(MainActivity.this, AudioForwardService.class)
                            .setAction(AudioForwardService.ACTION_GAIN).putExtra("gain", p / 100f);
                    // Gain updates do not start a foreground audio session.
                    startService(i);
                }
            }
            public void onStartTrackingTouch(SeekBar s) {}
            public void onStopTrackingTouch(SeekBar s) {}
        });
        LinearLayout.LayoutParams seekParams = params(-1, -2);
        seekParams.topMargin = dp(8);
        gainCard.addView(gainSeek, seekParams);
        TextView gainHint = label("Adjust the incoming USB audio level", 12, MUTED, false);
        gainCard.addView(gainHint);
        root.addView(gainCard);

        LinearLayout meterCard = card();
        meterCard.addView(label("LIVE SPECTRUM ANALYZER", 12, CYAN, true));
        TextView leftLabel = label("LEFT CHANNEL  (L)", 11, WHITE, true);
        leftLabel.setPadding(0, dp(12), 0, dp(4));
        meterCard.addView(leftLabel);
        spectrumLeft = new SpectrumView(this);
        meterCard.addView(spectrumLeft, params(-1, 92));
        TextView rightLabel = label("RIGHT CHANNEL  (R)", 11, WHITE, true);
        rightLabel.setPadding(0, dp(14), 0, dp(4));
        meterCard.addView(rightLabel);
        spectrumRight = new SpectrumView(this);
        meterCard.addView(spectrumRight, params(-1, 92));
        TextView meterHint = label("8 frequency bands  •  Real-time audio analysis", 11, MUTED, false);
        meterHint.setPadding(0, dp(10), 0, 0);
        meterCard.addView(meterHint);
        root.addView(meterCard);

        LinearLayout controlCard = card();
        TextView controlTitle = label("TRANSMISSION", 12, CYAN, true);
        controlCard.addView(controlTitle);
        TextView format = label("MONO INPUT  •  STEREO OUTPUT (L / R)", 12, MUTED, true);
        format.setPadding(0, dp(12), 0, dp(16));
        controlCard.addView(format);
        Button start = actionButton("START TRANSMISSION", true);
        start.setOnClickListener(v -> startAudio());
        controlCard.addView(start, params(-1, 52));
        Button stop = actionButton("STOP TRANSMISSION", false);
        stop.setOnClickListener(v -> {
            stopService(new Intent(this, AudioForwardService.class));
            setStatus("Stopped");
        });
        LinearLayout.LayoutParams stopParams = params(-1, 48);
        stopParams.topMargin = dp(10);
        controlCard.addView(stop, stopParams);
        root.addView(controlCard);

        LinearLayout statusCard = card();
        statusCard.addView(label("SYSTEM STATUS", 12, CYAN, true));
        state = label("Ready - connect your devices", 14, WHITE, false);
        state.setPadding(0, dp(12), 0, dp(2));
        statusCard.addView(state);
        root.addView(statusCard);

        TextView footer = label("For music transmission • USB OTG required • Bluetooth A2DP may add audio delay", 11, MUTED, false);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(dp(8), dp(18), dp(8), 0);
        root.addView(footer);

        FrameLayout frame = new FrameLayout(this);
        frame.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout splash = new LinearLayout(this);
        splash.setOrientation(LinearLayout.VERTICAL);
        splash.setGravity(Gravity.CENTER);
        splash.setBackgroundColor(BG);
        TextView logo = label("NFL", 76, WHITE, true);
        logo.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        logo.setLetterSpacing(0.12f);
        logo.setGravity(Gravity.CENTER);
        logo.setShadowLayer(dp(22), 0, 0, CYAN);
        splash.addView(logo);

        View logoAccent = new View(this);
        GradientDrawable accentBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.TRANSPARENT, CYAN, BLUE, Color.TRANSPARENT});
        accentBg.setCornerRadius(dp(3));
        logoAccent.setBackground(accentBg);
        LinearLayout.LayoutParams accentParams = params(126, 3);
        accentParams.topMargin = dp(3);
        accentParams.bottomMargin = dp(14);
        splash.addView(logoAccent, accentParams);

        TextView splashSub = label("BT TRANSMITTER", 16, CYAN, true);
        splashSub.setLetterSpacing(0.16f);
        splashSub.setGravity(Gravity.CENTER);
        splash.addView(splashSub);
        TextView tagline = label("WIRELESS AUDIO  •  LIVE TRANSMISSION", 10, MUTED, true);
        tagline.setLetterSpacing(0.10f);
        tagline.setGravity(Gravity.CENTER);
        tagline.setPadding(0, dp(18), 0, 0);
        splash.addView(tagline);
        frame.addView(splash, new FrameLayout.LayoutParams(-1, -1));
        // Keep the splash visible long enough for its first frame to be drawn.
        logo.setScaleX(0.62f);
        logo.setScaleY(0.62f);
        logo.setAlpha(0f);
        splashSub.setAlpha(0f);
        tagline.setAlpha(0f);
        setContentView(frame);

        frame.post(() -> {
            logo.animate().alpha(1f).scaleX(1.08f).scaleY(1.08f)
                    .setDuration(600).withEndAction(() ->
                            logo.animate().scaleX(1f).scaleY(1f).setDuration(180).start()).start();
            splashSub.animate().alpha(1f).setStartDelay(250)
                    .setDuration(550).start();
            tagline.animate().alpha(1f).setStartDelay(500)
                    .setDuration(500).start();

            // Remove the splash after a fixed hold, even if system animations are disabled.
            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                splash.animate().alpha(0f).setDuration(450)
                        .withEndAction(() -> frame.removeView(splash)).start();
                // Fallback removal if animator callbacks are suppressed by system settings.
                new Handler(Looper.getMainLooper()).postDelayed(() -> {
                    if (splash.getParent() == frame) frame.removeView(splash);
                }, 550);
            }, 1900);
        });
    }

    private class SpectrumView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int[] values = new int[8];
        SpectrumView(Context context) { super(context); }
        void setBands(int[] bands) {
            for (int i = 0; i < 8; i++) values[i] = Math.max(0, Math.min(100, bands.length > i ? bands[i] : 0));
            invalidate();
        }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float gap = dp(7), barWidth = (getWidth() - gap * 7) / 8f;
            float base = getHeight() - dp(17), maxHeight = getHeight() - dp(24);
            String[] labels = {"80","160","315","630","1.2k","2.5k","5k","10k"};
            for (int i = 0; i < 8; i++) {
                float x = i * (barWidth + gap), h = maxHeight * values[i] / 100f;
                paint.setShader(new android.graphics.LinearGradient(x, base-h, x, base,
                    new int[]{CYAN, BLUE, Color.rgb(35,86,180)}, null, android.graphics.Shader.TileMode.CLAMP));
                canvas.drawRoundRect(new RectF(x, base-h, x+barWidth, base), dp(4), dp(4), paint);
                paint.setShader(null);
                paint.setColor(MUTED); paint.setTextSize(dp(8)); paint.setTextAlign(Paint.Align.CENTER);
                canvas.drawText(labels[i], x + barWidth/2f, getHeight()-dp(2), paint);
            }
        }
    }

    private LinearLayout card() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(17), dp(16), dp(17), dp(16));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(PANEL);
        bg.setCornerRadius(dp(18));
        // Subtle electric-blue neon edge around each menu panel.
        bg.setStroke(dp(1), Color.rgb(35, 164, 255));
        box.setBackground(bg);
        box.setElevation(dp(8));
        LinearLayout.LayoutParams p = params(-1, -2);
        p.bottomMargin = dp(14);
        box.setLayoutParams(p);
        return box;
    }

    private TextView label(String value, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return t;
    }

    private Button actionButton(String text, boolean primary) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(13);
        b.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        b.setTextColor(WHITE);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(primary ? BLUE : Color.rgb(43, 57, 78));
        bg.setCornerRadius(dp(13));
        bg.setStroke(dp(1), primary ? CYAN : Color.rgb(48, 133, 205));
        b.setBackground(bg);
        b.setAllCaps(false);
        return b;
    }

    private LinearLayout.LayoutParams params(int width, int height) {
        return new LinearLayout.LayoutParams(width < 0 ? width : dp(width), height < 0 ? height : dp(height));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void setStatus(String message) {
        if (state != null) state.setText(message);
    }

    private void refreshDevices() {
        AudioManager am = (AudioManager)getSystemService(AUDIO_SERVICE);
        boolean usb = false, a2dp = false;
        if (Build.VERSION.SDK_INT >= 23) {
            for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_INPUTS)) {
                if (d.getType() == AudioDeviceInfo.TYPE_USB_DEVICE || d.getType() == AudioDeviceInfo.TYPE_USB_HEADSET) usb = true;
            }
            for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                if (d.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) a2dp = true;
            }
        }
        usbStatus.setText("USB input  •  " + (usb ? "Connected" : "Not detected - connect OTG"));
        usbStatus.setTextColor(usb ? CYAN : WHITE);
        btStatus.setText("Bluetooth output  •  " + (a2dp ? "Connected" : "Not detected - pair speaker"));
        btStatus.setTextColor(a2dp ? CYAN : WHITE);
    }

    private void startAudio() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_AUDIO);
            return;
        }
        Intent i = new Intent(this, AudioForwardService.class)
                .setAction(AudioForwardService.ACTION_START).putExtra("gain", gain / 100f);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
        else startService(i);
        setStatus("Starting audio transmission...");
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == REQ_AUDIO && results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) startAudio();
        else if (request == REQ_AUDIO) setStatus("Microphone permission denied");
    }
}

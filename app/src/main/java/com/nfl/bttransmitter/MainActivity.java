package com.nfl.bttransmitter;

import android.Manifest;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.view.MotionEvent;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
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

    private TextView usbStatus, btStatus, state, gainValue, bufferValue;
    private SeekBar bufferSeek;
    private Button applyBufferButton;
    private int bufferFrames = 512;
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
        bufferFrames = getSharedPreferences("audio_settings", MODE_PRIVATE).getInt("buffer_frames", 512);
        bufferFrames = Math.max(16, Math.min(2048, bufferFrames));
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
        ImageView brand = new ImageView(this);
        brand.setImageResource(R.drawable.nfl_logo);
        brand.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams brandParams = params(-1, 210);
        hero.addView(brand, brandParams);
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

        LinearLayout bufferCard = card();
        bufferCard.addView(label("AUDIO BUFFER", 12, CYAN, true));
        LinearLayout bufferRow = new LinearLayout(this);
        bufferRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView bufferDesc = label("Output buffer", 16, WHITE, true);
        bufferRow.addView(bufferDesc, new LinearLayout.LayoutParams(0, -2, 1));
        bufferValue = label(bufferFrames + " frames", 18, CYAN, true);
        bufferRow.addView(bufferValue);
        bufferCard.addView(bufferRow);
        bufferSeek = new SeekBar(this);
        bufferSeek.setMax(127); // 16 to 2048 frames, 16-frame increments
        bufferSeek.setProgress((bufferFrames - 16) / 16);
        bufferSeek.setProgressTintList(ColorStateList.valueOf(BLUE));
        bufferSeek.setThumbTintList(ColorStateList.valueOf(CYAN));
        bufferSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean user) {
                bufferValue.setText((p * 16 + 16) + " frames");
                if (user && applyBufferButton != null) applyBufferButton.setText("APPLY BUFFER");
            }
            public void onStartTrackingTouch(SeekBar s) {}
            public void onStopTrackingTouch(SeekBar s) {}
        });
        LinearLayout.LayoutParams bufferSeekParams = params(-1, -2);
        bufferSeekParams.topMargin = dp(8);
        bufferCard.addView(bufferSeek, bufferSeekParams);
        TextView bufferHint = label("16–2048 frames • 16-frame steps. Very small values may be clamped by Android or cause dropouts.", 12, MUTED, false);
        bufferCard.addView(bufferHint);
        applyBufferButton = actionButton("APPLY BUFFER", true);
        LinearLayout.LayoutParams applyBufferParams = params(-1, 46);
        applyBufferParams.topMargin = dp(12);
        bufferCard.addView(applyBufferButton, applyBufferParams);
        applyBufferButton.setOnClickListener(v -> applyBufferSettings());
        root.addView(bufferCard);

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
        styleDangerButton(stop);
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
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.nfl_logo);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams splashLogoParams = params(310, 310);
        splash.addView(logo, splashLogoParams);

        TextView tagline = label("WIRELESS AUDIO  •  LIVE TRANSMISSION", 10, MUTED, true);
        tagline.setLetterSpacing(0.10f);
        tagline.setGravity(Gravity.CENTER);
        tagline.setPadding(0, dp(8), 0, 0);
        splash.addView(tagline);
        frame.addView(splash, new FrameLayout.LayoutParams(-1, -1));
        // Keep the splash visible long enough for its first frame to be drawn.
        logo.setScaleX(0.82f);
        logo.setScaleY(0.82f);
        logo.setAlpha(0f);
        tagline.setAlpha(0f);
        setContentView(frame);

        frame.post(() -> {
            logo.animate().alpha(1f).scaleX(1.04f).scaleY(1.04f)
                    .setDuration(600).withEndAction(() ->
                            logo.animate().scaleX(1f).scaleY(1f).setDuration(180).start()).start();
            tagline.animate().alpha(1f).setStartDelay(350)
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
        private final float[] values = new float[8];
        private final int[] targets = new int[8];
        private final Handler animationHandler = new Handler(Looper.getMainLooper());
        private boolean framePending = false;
        private final Runnable animationFrame = new Runnable() {
            @Override public void run() {
                framePending = false;
                boolean moving = false;
                for (int i = 0; i < 8; i++) {
                    float difference = targets[i] - values[i];
                    // Quick attack, slower release: lively but not jittery.
                    float factor = difference > 0 ? 0.42f : 0.14f;
                    values[i] += difference * factor;
                    if (Math.abs(difference) > 0.7f) moving = true;
                    else values[i] = targets[i];
                }
                invalidate();
                if (moving) scheduleFrame();
            }
        };

        SpectrumView(Context context) { super(context); }

        void setBands(int[] bands) {
            for (int i = 0; i < 8; i++)
                targets[i] = Math.max(0, Math.min(100, bands.length > i ? bands[i] : 0));
            scheduleFrame();
        }

        private void scheduleFrame() {
            if (!framePending) {
                framePending = true;
                animationHandler.postDelayed(animationFrame, 40); // about 25 FPS
            }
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

        @Override protected void onDetachedFromWindow() {
            animationHandler.removeCallbacks(animationFrame);
            framePending = false;
            super.onDetachedFromWindow();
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
        GradientDrawable rippleMask = new GradientDrawable();
        rippleMask.setColor(Color.WHITE);
        rippleMask.setCornerRadius(dp(13));
        // Native ripple plus a small press scale gives clear touch feedback.
        b.setBackground(new RippleDrawable(
                ColorStateList.valueOf(Color.argb(75, 80, 225, 255)), bg, rippleMask));
        b.setAllCaps(false);
        b.setMinHeight(dp(46));
        b.setOnTouchListener((view, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                view.animate().scaleX(0.975f).scaleY(0.975f).alpha(0.88f)
                        .setDuration(75).start();
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                view.animate().scaleX(1f).scaleY(1f).alpha(1f)
                        .setDuration(115).start();
            }
            return false;
        });
        return b;
    }

    private void styleDangerButton(Button button) {
        GradientDrawable red = new GradientDrawable();
        red.setColor(Color.rgb(190, 45, 58));
        red.setCornerRadius(dp(13));
        red.setStroke(dp(1), Color.rgb(255, 105, 115));
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(13));
        button.setBackground(new RippleDrawable(
                ColorStateList.valueOf(Color.argb(90, 255, 190, 190)), red, mask));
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

    private void applyBufferSettings() {
        bufferFrames = Math.max(16, Math.min(2048, bufferSeek.getProgress() * 16 + 16));
        getSharedPreferences("audio_settings", MODE_PRIVATE).edit()
                .putInt("buffer_frames", bufferFrames).apply();
        Intent i = new Intent(this, AudioForwardService.class)
                .setAction(AudioForwardService.ACTION_BUFFER)
                .putExtra("bufferFrames", bufferFrames);
        startService(i);
        if (applyBufferButton != null) applyBufferButton.setText("APPLIED");
        setStatus("Buffer setting applied: " + bufferFrames + " frames");
    }

    private void startAudio() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_AUDIO);
            return;
        }
        Intent i = new Intent(this, AudioForwardService.class)
                .setAction(AudioForwardService.ACTION_START).putExtra("gain", gain / 100f)
                .putExtra("bufferFrames", bufferFrames);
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

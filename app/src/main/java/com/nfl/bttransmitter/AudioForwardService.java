package com.nfl.bttransmitter;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.IBinder;
import android.os.Process;

public class AudioForwardService extends Service {
    public static final String ACTION_START = "com.nfl.bttransmitter.START";
    public static final String ACTION_GAIN = "com.nfl.bttransmitter.GAIN";
    public static final String ACTION_BUFFER = "com.nfl.bttransmitter.BUFFER";
    public static final String ACTION_STATUS = "com.nfl.bttransmitter.STATUS";
    public static final String ACTION_LEVEL = "com.nfl.bttransmitter.LEVEL";
    private static final String CHANNEL = "nfl_audio_tx";
    private volatile boolean running = false;
    private volatile float gain = 0.5f;
    private volatile int bufferFrames = 512;
    private Thread worker;
    private AudioRecord recorder;
    private AudioTrack player;

    // Precompute the Hann window and Goertzel coefficients once, not on the
    // audio thread every time a spectrum frame is analyzed.
    private static final int ANALYSIS_SIZE = 2048;
    private static final double[] SPECTRUM_FREQUENCIES = {80, 160, 315, 630, 1250, 2500, 5000, 10000};
    private static final double[] SPECTRUM_WINDOW = new double[ANALYSIS_SIZE];
    private static final double[] SPECTRUM_COEFFICIENTS = new double[SPECTRUM_FREQUENCIES.length];
    static {
        for (int i = 0; i < ANALYSIS_SIZE; i++)
            SPECTRUM_WINDOW[i] = 0.5 - 0.5 * Math.cos(2.0 * Math.PI * i / (ANALYSIS_SIZE - 1));
        for (int i = 0; i < SPECTRUM_FREQUENCIES.length; i++)
            SPECTRUM_COEFFICIENTS[i] = 2.0 * Math.cos(2.0 * Math.PI * SPECTRUM_FREQUENCIES[i] / 48000.0);
    }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (intent != null && ACTION_GAIN.equals(intent.getAction())) {
            gain = intent.getFloatExtra("gain", 0.5f);
            return START_NOT_STICKY;
        }
        if (intent != null && ACTION_BUFFER.equals(intent.getAction())) {
            bufferFrames = clampBufferFrames(intent.getIntExtra("bufferFrames", bufferFrames));
            AudioTrack activePlayer = player;
            if (activePlayer != null && activePlayer.getState() == AudioTrack.STATE_INITIALIZED) {
                try {
                    int capacity = activePlayer.getBufferCapacityInFrames();
                    int requested = capacity > 0 ? Math.min(capacity, bufferFrames) : bufferFrames;
                    int actual = activePlayer.setBufferSizeInFrames(requested);
                    sendStatus("buffer applied: " + actual + " frames");
                } catch (Exception e) {
                    sendStatus("buffer saved for next start: " + safeMessage(e));
                }
            } else {
                // If startup is already in progress, the worker will use the new
                // value when it creates AudioTrack. Otherwise this was only a
                // settings update; do not leave an idle started service behind.
                if (worker == null || !worker.isAlive()) stopSelf();
            }
            return START_NOT_STICKY;
        }
        if (running || (worker != null && worker.isAlive())) return START_NOT_STICKY;
        gain = intent == null ? 0.5f : intent.getFloatExtra("gain", 0.5f);
        if (intent != null) bufferFrames = clampBufferFrames(intent.getIntExtra("bufferFrames", bufferFrames));
        createChannel();
        startForeground(7, notification("Checking USB and Bluetooth…"));
        sendStatus("checking USB and Bluetooth…");
        worker = new Thread(this::audioLoop, "NFL-Audio-Forward");
        worker.start();
        return START_NOT_STICKY;
    }

    private void audioLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
        final int rate = 48000;
        try {
            AudioManager am = (AudioManager)getSystemService(Context.AUDIO_SERVICE);
            AudioDeviceInfo usb = findDevice(am, AudioManager.GET_DEVICES_INPUTS, true);
            AudioDeviceInfo bt = findDevice(am, AudioManager.GET_DEVICES_OUTPUTS, false);
            if (usb == null) throw new IllegalStateException("USB audio input not found. Reconnect the OTG soundcard, then tap REFRESH DEVICES.");
            if (bt == null) throw new IllegalStateException("Bluetooth A2DP output not found. Connect the Bluetooth speaker first.");

            sendStatus("opening USB mono input…");
            int minIn = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            int minOut = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
            if (minIn <= 0) throw new IllegalStateException("Android rejected 48 kHz mono USB capture (code " + minIn + "). This soundcard may need another sample rate.");
            if (minOut <= 0) throw new IllegalStateException("Android cannot create stereo audio output (code " + minOut + ").");

            recorder = new AudioRecord(MediaRecorder.AudioSource.MIC, rate,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                    minIn);
            if (recorder.getState() != AudioRecord.STATE_INITIALIZED)
                throw new IllegalStateException("USB AudioRecord could not initialize. Check USB permission, OTG power, and soundcard compatibility.");
            if (!recorder.setPreferredDevice(usb))
                throw new IllegalStateException("Android refused to route microphone input to the USB soundcard.");

            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
            AudioFormat fmt = new AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build();
            AudioTrack.Builder trackBuilder = new AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(fmt)
                    // Use Android's minimum supported output buffer; avoid adding
                    // an unnecessary 4096-byte floor to the playback queue.
                    .setBufferSizeInBytes(Math.max(minOut, 2048 * 4))
                    .setTransferMode(AudioTrack.MODE_STREAM);
            // This API exists from Android 8.0 (API 26). It is a request to
            // Android; Bluetooth A2DP may still impose its own unavoidable delay.
            if (Build.VERSION.SDK_INT >= 26) {
                trackBuilder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY);
            }
            player = trackBuilder.build();
            if (player.getState() != AudioTrack.STATE_INITIALIZED)
                throw new IllegalStateException("Bluetooth audio output could not initialize.");

            // Apply the user-selected app-side output buffer. Android clamps this
            // to the device's supported range; Bluetooth A2DP adds its own buffering.
            int trackCapacity = player.getBufferCapacityInFrames();
            if (trackCapacity > 0) {
                player.setBufferSizeInFrames(Math.min(trackCapacity, bufferFrames));
            }

            if (!player.setPreferredDevice(bt))
                throw new IllegalStateException("Android refused to select the Bluetooth A2DP speaker.");

            recorder.startRecording();
            player.play();
            running = true;
            sendStatus("transmitting — USB mono to Bluetooth stereo");
            updateNotification("Transmitting USB audio to Bluetooth");

            // 128 mono frames = about 2.7 ms at 48 kHz. This reduces the
            // app-side processing chunk; A2DP still adds its own device-dependent delay.
            short[] mono = new short[128];
            short[] stereo = new short[256];
            int silentReads = 0;
            short[] analysis = new short[2048];
            int analysisCount = 0;
            long lastMeterUpdate = 0;
            while (running) {
                int n = recorder.read(mono, 0, mono.length, AudioRecord.READ_BLOCKING);
                if (n < 0) throw new IllegalStateException("USB audio read failed (code " + n + ").");
                if (n == 0) continue;
                boolean hasSignal = false;
                int peak = 0;
                for (int j = 0; j < n; j++) {
                    int v = Math.round(mono[j] * gain);
                    if (v > 32767) v = 32767;
                    if (v < -32768) v = -32768;
                    short sample = (short)v;
                    peak = Math.max(peak, Math.abs(v));
                    stereo[j * 2] = sample;
                    stereo[j * 2 + 1] = sample;
                    if (Math.abs((int)mono[j]) > 120) hasSignal = true;
                }
                if (hasSignal) silentReads = 0; else silentReads++;
                long now = android.os.SystemClock.elapsedRealtime();
                for (int j = 0; j < n; j++) {
                    analysis[analysisCount++] = mono[j];
                    if (analysisCount == analysis.length) {
                        int[] bands = calculateSpectrum(analysis);
                        Intent meter = new Intent(ACTION_LEVEL).setPackage(getPackageName()).putExtra("bands", bands);
                        sendBroadcast(meter);
                        analysisCount = 0;
                        lastMeterUpdate = now;
                    }
                }
                int offset = 0, total = n * 2;
                while (offset < total && running) {
                    int written = player.write(stereo, offset, total - offset, AudioTrack.WRITE_BLOCKING);
                    if (written < 0) throw new IllegalStateException("Bluetooth audio write failed (code " + written + ").");
                    if (written == 0) break;
                    offset += written;
                }
                if (silentReads == 250) sendStatus("transmitting — no input signal detected; check the soundcard input");
            }
        } catch (SecurityException e) {
            sendStatus("permission error: " + safeMessage(e));
        } catch (Exception e) {
            sendStatus("error: " + safeMessage(e));
        } finally {
            running = false;
            releaseAudio();
            stopForeground(true);
            stopSelf();
        }
    }

    private int clampBufferFrames(int value) {
        return Math.max(128, Math.min(2048, value));
    }

    private int[] calculateSpectrum(short[] samples) {
        final int n = Math.min(samples.length, ANALYSIS_SIZE);
        int[] result = new int[SPECTRUM_FREQUENCIES.length];
        for (int band = 0; band < SPECTRUM_FREQUENCIES.length; band++) {
            double coeff = SPECTRUM_COEFFICIENTS[band], q1 = 0, q2 = 0;
            for (int i = 0; i < n; i++) {
                double q0 = samples[i] * SPECTRUM_WINDOW[i] + coeff * q1 - q2;
                q2 = q1; q1 = q0;
            }
            double power = q1*q1 + q2*q2 - coeff*q1*q2;
            double amplitude = Math.sqrt(Math.max(0, power)) / (n * 32768.0);
            double db = 20.0 * Math.log10(Math.max(0.00001, amplitude));
            result[band] = (int)Math.max(0, Math.min(100, (db + 75.0) * 1.33));
        }
        return result;
    }

    private AudioDeviceInfo findDevice(AudioManager am, int kind, boolean input) {
        if (Build.VERSION.SDK_INT < 23) return null;
        for (AudioDeviceInfo d : am.getDevices(kind)) {
            int type = d.getType();
            if (input && (type == AudioDeviceInfo.TYPE_USB_DEVICE || type == AudioDeviceInfo.TYPE_USB_HEADSET)) return d;
            if (!input && type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) return d;
        }
        return null;
    }

    private String safeMessage(Exception e) {
        String m = e.getMessage();
        return (m == null || m.trim().isEmpty()) ? e.getClass().getSimpleName() : m;
    }

    private void sendStatus(String message) {
        Intent i = new Intent(ACTION_STATUS).setPackage(getPackageName()).putExtra("message", message);
        sendBroadcast(i);
        updateNotification(message);
    }

    private void releaseAudio() {
        try { if (recorder != null) { if (recorder.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) recorder.stop(); recorder.release(); } } catch (Exception ignored) {}
        try { if (player != null) { player.pause(); player.flush(); player.stop(); player.release(); } } catch (Exception ignored) {}
        recorder = null; player = null;
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel c = new NotificationChannel(CHANNEL, "NFL BT audio transmission", NotificationManager.IMPORTANCE_LOW);
            ((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).createNotificationChannel(c);
        }
    }

    private Notification notification(String msg) {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        return b.setContentTitle("NFL BT Transmitter").setContentText(msg)
                .setSmallIcon(android.R.drawable.ic_media_play).setOngoing(true).build();
    }

    private void updateNotification(String msg) {
        NotificationManager nm = (NotificationManager)getSystemService(NOTIFICATION_SERVICE);
        nm.notify(7, notification(msg));
    }

    @Override public void onDestroy() {
        running = false;
        if (worker != null) worker.interrupt();
        releaseAudio();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
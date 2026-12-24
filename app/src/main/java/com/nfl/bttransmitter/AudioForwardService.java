package com.nfl.bttransmitter;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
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
    private static final String CHANNEL = "nfl_audio_tx";
    private volatile boolean running = false;
    private volatile float gain = 1.0f;
    private Thread worker;
    private AudioRecord recorder;
    private AudioTrack player;

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (intent != null && ACTION_GAIN.equals(intent.getAction())) { gain = intent.getFloatExtra("gain", 1f); return START_STICKY; }
        if (running) return START_STICKY;
        gain = intent == null ? 1f : intent.getFloatExtra("gain", 1f);
        createChannel();
        startForeground(7, notification("Preparing audio devices…"));
        worker = new Thread(this::audioLoop, "NFL-Audio-Forward"); worker.start();
        return START_STICKY;
    }

    private void audioLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
        final int rate = 44100;
        int minIn = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        int minOut = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
        if (minIn <= 0 || minOut <= 0) { stopSelf(); return; }
        int inBuffer = Math.max(minIn * 2, 4096);
        int outBuffer = Math.max(minOut * 2, 8192);
        try {
            recorder = new AudioRecord(MediaRecorder.AudioSource.MIC, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, inBuffer);
            if (Build.VERSION.SDK_INT >= 23) {
                AudioManager am = (AudioManager)getSystemService(Context.AUDIO_SERVICE);
                AudioDeviceInfo usb = null;
                for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_INPUTS)) if (d.getType() == AudioDeviceInfo.TYPE_USB_DEVICE || d.getType() == AudioDeviceInfo.TYPE_USB_HEADSET) { usb = d; break; }
                if (usb != null) recorder.setPreferredDevice(usb);
            }
            player = new AudioTrack.Builder().setAudioAttributes(new android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA).setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC).build()).setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build()).setBufferSizeInBytes(outBuffer).setTransferMode(AudioTrack.MODE_STREAM).build();
            if (recorder.getState() != AudioRecord.STATE_INITIALIZED || player.getState() != AudioTrack.STATE_INITIALIZED) { stopSelf(); return; }
            recorder.startRecording(); player.play(); running = true;
            short[] mono = new short[1024]; short[] stereo = new short[2048];
            while (running) {
                int n = recorder.read(mono, 0, mono.length);
                if (n < 0) break;
                for (int j = 0; j < n; j++) { int v = Math.round(mono[j] * gain); if (v > 32767) v = 32767; if (v < -32768) v = -32768; short s = (short)v; stereo[j*2] = s; stereo[j*2+1] = s; }
                int offset = 0, total = n * 2;
                while (offset < total && running) { int w = player.write(stereo, offset, total - offset); if (w <= 0) break; offset += w; }
            }
        } catch (Exception ignored) { }
        finally { running = false; releaseAudio(); stopForeground(true); stopSelf(); }
    }

    private void releaseAudio() { try { if (recorder != null) { recorder.stop(); recorder.release(); } } catch (Exception ignored) {} try { if (player != null) { player.pause(); player.flush(); player.stop(); player.release(); } } catch (Exception ignored) {} recorder = null; player = null; }
    private void createChannel() { if (Build.VERSION.SDK_INT >= 26) { NotificationChannel c = new NotificationChannel(CHANNEL, "NFL BT audio transmission", NotificationManager.IMPORTANCE_LOW); ((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).createNotificationChannel(c); } }
    private Notification notification(String msg) { Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this); return b.setContentTitle("NFL BT Transmitter").setContentText(msg).setSmallIcon(android.R.drawable.ic_media_play).setOngoing(true).build(); }
    @Override public void onDestroy() { running = false; if (worker != null) worker.interrupt(); releaseAudio(); super.onDestroy(); }
    @Override public IBinder onBind(Intent intent) { return null; }
}

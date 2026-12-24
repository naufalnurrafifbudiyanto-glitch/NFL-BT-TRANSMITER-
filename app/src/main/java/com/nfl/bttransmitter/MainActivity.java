package com.nfl.bttransmitter;

import android.Manifest;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

public class MainActivity extends Activity {
    private static final int REQ_AUDIO = 10;
    private TextView usbStatus, btStatus, state;
    private int gain = 50;
    private final BroadcastReceiver statusReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (AudioForwardService.ACTION_STATUS.equals(i.getAction())) {
                String message = i.getStringExtra("message");
                if (message != null && state != null) state.setText("Status: " + message);
            }
        }
    };

    @Override public void onCreate(Bundle b) { super.onCreate(b); buildUi(); refreshDevices(); }
    @Override protected void onStart() {
        super.onStart();
        IntentFilter f = new IntentFilter(AudioForwardService.ACTION_STATUS);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(statusReceiver, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(statusReceiver, f);
    }
    @Override protected void onStop() { try { unregisterReceiver(statusReceiver); } catch (Exception ignored) {} super.onStop(); }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(28,36,28,24); root.setBackgroundColor(0xff101820);
        TextView title=text("NFL BT TRANSMITTER",25,0xffffffff); title.setGravity(Gravity.CENTER); root.addView(title);
        TextView sub=text("USB AUDIO  →  BLUETOOTH",13,0xff55d6be); sub.setGravity(Gravity.CENTER); root.addView(sub);
        usbStatus=text("USB input: checking…",16,0xffffffff); root.addView(usbStatus);
        btStatus=text("Bluetooth output: checking…",16,0xffffffff); root.addView(btStatus);
        TextView mono=text("INPUT MONO  •  OUTPUT STEREO (L + R)",13,0xff55d6be); root.addView(mono);
        TextView gainLabel=text("Input gain: 50%",16,0xffffffff); root.addView(gainLabel);
        SeekBar seek=new SeekBar(this); seek.setMax(200); seek.setProgress(gain);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s,int p,boolean u) {
                gain=p; gainLabel.setText("Input gain: "+p+"%");
                if (u) { Intent i=new Intent(MainActivity.this,AudioForwardService.class).setAction(AudioForwardService.ACTION_GAIN).putExtra("gain",p/100f); startService(i); }
            }
            public void onStartTrackingTouch(SeekBar s) {}
            public void onStopTrackingTouch(SeekBar s) {}
        }); root.addView(seek);
        Button start=new Button(this); start.setText("START TRANSMISSION"); start.setOnClickListener(v->startAudio()); root.addView(start);
        Button stop=new Button(this); stop.setText("STOP"); stop.setOnClickListener(v->{stopService(new Intent(this,AudioForwardService.class)); state.setText("Status: stopped");}); root.addView(stop);
        state=text("Status: ready",16,0xffffffff); root.addView(state);
        Button refresh=new Button(this); refresh.setText("REFRESH DEVICES"); refresh.setOnClickListener(v->refreshDevices()); root.addView(refresh);
        TextView note=text("USB host/OTG and a compatible USB Audio Class sound card are required. Bluetooth A2DP adds delay.",12,0xffb0bec5); root.addView(note);
        setContentView(root);
    }
    private TextView text(String s,int size,int color) { TextView t=new TextView(this); t.setText(s); t.setTextSize(size); t.setTextColor(color); t.setPadding(0,18,0,18); return t; }

    private void refreshDevices() {
        AudioManager am=(AudioManager)getSystemService(AUDIO_SERVICE); boolean usb=false,a2dp=false;
        if (Build.VERSION.SDK_INT>=23) {
            for(AudioDeviceInfo d:am.getDevices(AudioManager.GET_DEVICES_INPUTS))
                if(d.getType()==AudioDeviceInfo.TYPE_USB_DEVICE||d.getType()==AudioDeviceInfo.TYPE_USB_HEADSET) usb=true;
            for(AudioDeviceInfo d:am.getDevices(AudioManager.GET_DEVICES_OUTPUTS))
                if(d.getType()==AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) a2dp=true;
        }
        usbStatus.setText("USB input: "+(usb?"USB audio device detected":"not detected — connect OTG soundcard"));
        btStatus.setText("Bluetooth output: "+(a2dp?"A2DP device detected":"not detected — pair speaker in Settings"));
    }
    private void startAudio() {
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},REQ_AUDIO); return;
        }
        Intent i=new Intent(this,AudioForwardService.class).setAction(AudioForwardService.ACTION_START).putExtra("gain",gain/100f);
        if(Build.VERSION.SDK_INT>=26) startForegroundService(i); else startService(i);
        state.setText("Status: requesting audio devices…");
    }
    @Override public void onRequestPermissionsResult(int r,String[] p,int[] g) {
        super.onRequestPermissionsResult(r,p,g);
        if(r==REQ_AUDIO&&g.length>0&&g[0]==PackageManager.PERMISSION_GRANTED) startAudio();
        else if(r==REQ_AUDIO) state.setText("Status: microphone permission denied");
    }
}

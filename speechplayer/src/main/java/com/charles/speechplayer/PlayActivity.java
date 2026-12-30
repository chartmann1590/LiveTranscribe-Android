package com.charles.speechplayer;

import android.app.Activity;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.widget.TextView;

public class PlayActivity extends Activity {
    private MediaPlayer player;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        TextView text = new TextView(this);
        text.setText("Playing speech clip");
        text.setTextSize(28);
        text.setPadding(40, 160, 40, 40);
        setContentView(text);
        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build();
        player = MediaPlayer.create(this, R.raw.speech, attrs, 0);
        player.setLooping(true);
        player.start();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (player != null) player.release();
    }
}

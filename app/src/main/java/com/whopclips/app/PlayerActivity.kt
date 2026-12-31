package com.whopclips.app

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.MediaController
import android.widget.VideoView

class PlayerActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); Engine.start(this); val f = Engine.file(intent.getStringExtra("id") ?: "", intent.getIntExtra("n", 0)) ?: return finish()
        val v = VideoView(this); val box = FrameLayout(this).apply { setBackgroundColor(0xFF000000.toInt()); addView(v, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER)) }; setContentView(box)
        v.setMediaController(MediaController(this).apply { setAnchorView(v) }); v.setVideoPath(f.path); v.setOnPreparedListener { v.start() }; v.setOnErrorListener { _, _, _ -> finish(); true }
    }
}

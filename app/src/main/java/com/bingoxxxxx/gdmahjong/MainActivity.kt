package com.bingoxxxxx.gdmahjong

import android.os.Bundle
import android.view.WindowManager
import android.app.Activity
import com.bingoxxxxx.gdmahjong.ui.MahjongView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 全屏（兼容老写法，鸿蒙4.2/安卓17均可用）
        window.setFlags(
            WindowManager.LayoutParams.FLAG_FULLSCREEN,
            WindowManager.LayoutParams.FLAG_FULLSCREEN
        )
        setContentView(MahjongView(this))
    }
}

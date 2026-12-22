package com.bingoxxxxx.gdmahjong

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.view.WindowManager
import android.widget.EditText
import android.widget.Toast
import com.bingoxxxxx.gdmahjong.game.Cloud
import com.bingoxxxxx.gdmahjong.ui.LobbyView
import com.bingoxxxxx.gdmahjong.ui.MahjongView
import org.json.JSONObject

class MainActivity : Activity() {
    private var lobbyNet = true
    private var roomCode: String? = null
    private var lastBackAt = 0L
    private var curGame: MahjongView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(
            WindowManager.LayoutParams.FLAG_FULLSCREEN,
            WindowManager.LayoutParams.FLAG_FULLSCREEN
        )
        showLobby()
    }

    override fun onBackPressed() {
        if (lobbyNet) {
            val now = System.currentTimeMillis()
            if (now - lastBackAt < 2000) { finish(); return }
            lastBackAt = now
            Toast.makeText(this, "再按一次返回键退出", Toast.LENGTH_SHORT).show()
            return
        }
        val mv = curGame
        if (mv == null || mv.isAtMenu()) {
            mv?.exitToLobby()
            roomCode = null
            showLobby()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("退出对局")
            .setMessage(if (roomCode != null) "退出后房间将解散（或离开房间），确定返回大厅？" else "确定退出当前对局返回大厅？")
            .setPositiveButton("退出") { _, _ ->
                mv?.exitToLobby()
                roomCode = null
                showLobby()
            }
            .setNegativeButton("继续玩", null)
            .show()
    }

    private fun showLobby() {
        lobbyNet = true
        roomCode = null
        curGame = null
        val lv = LobbyView(this)
        lv.onSingle = { startView(0, null) }
        lv.onCreate = { createRoom() }
        lv.onJoin = { joinRoom() }
        setContentView(lv)
    }

    private fun startView(role: Int, code: String?, guestSeat: Int = 2) {
        lobbyNet = false
        val mv = MahjongView(this, role = role, roomCode = code, guestSeat = guestSeat)
        curGame = mv
        setContentView(mv)
    }

    private fun createRoom() {
        val code = (1000..9999).random().toString()
        Toast.makeText(this, "正在创建房间…", Toast.LENGTH_SHORT).show()
        Cloud.createRoom(code) { ok ->
            runOnUiThread {
                if (!lobbyNet) return@runOnUiThread
                if (ok) {
                    roomCode = code
                    waitForGuest(code)
                } else {
                    Toast.makeText(this, "创建失败 · 请检查网络", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun waitForGuest(code: String) {
        val dlg = AlertDialog.Builder(this)
            .setTitle("房间码 $code")
            .setMessage("把 4 位房间码告诉好友，等 TA 加入…")
            .setCancelable(false)
            .setNegativeButton("取消") { _, _ ->
                roomCode?.let { Cloud.deleteRoom(it) }
                roomCode = null
                showLobby()
            }
            .create()
        dlg.show()
        pollGuest(code, dlg)
    }

    private fun pollGuest(code: String, dlg: AlertDialog) {
        Cloud.selectRoom(code, "guest_seen") { _, row ->
            runOnUiThread {
                if (!lobbyNet || roomCode != code) return@runOnUiThread
                if (row != null && !row.isNull("guest_seen")) {
                    dlg.dismiss()
                    startView(1, code)
                } else {
                    dlg.window?.decorView?.postDelayed({ if (lobbyNet && roomCode == code) pollGuest(code, dlg) }, 1500)
                }
            }
        }
    }

    private fun joinRoom() {
        val input = EditText(this)
        input.hint = "输入4位房间码"
        AlertDialog.Builder(this)
            .setTitle("加入房间")
            .setView(input)
            .setPositiveButton("加入") { _, _ ->
                val code = input.text.toString().trim()
                if (code.length == 4) verifyRoom(code)
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun verifyRoom(code: String) {
        Toast.makeText(this, "正在加入房间…", Toast.LENGTH_SHORT).show()
        Cloud.selectRoom(code, "code") { _, row ->
            runOnUiThread {
                if (!lobbyNet) return@runOnUiThread
                if (row != null) {
                    Cloud.rpc("mj_ping_host", JSONObject().put("p_code", code)) { _, _ -> }
                    Cloud.rpc("mj_join_room", JSONObject().put("p_code", code).put("p_name", guestName())) { ok, v ->
                        runOnUiThread {
                            if (!lobbyNet) return@runOnUiThread
                            var slot: Any? = if (ok) v else null
                            if (slot is org.json.JSONArray && slot.length() > 0) slot = slot.optInt(0, 0)
                            val s = when (val r = slot) {
                                is Int -> r
                                is java.lang.Long -> r.toInt()
                                is String -> (r.trim().toDoubleOrNull() ?: -2.0).toInt()
                                else -> -2
                            }
                            when (s) {
                                2, 3 -> startView(2, code, s)
                                0 -> { Toast.makeText(this, "房间人已满（1主机+2客人）", Toast.LENGTH_SHORT).show() }
                                else -> { Toast.makeText(this, "房间不存在或已解散", Toast.LENGTH_SHORT).show() }
                            }
                        }
                    }
                } else {
                    Toast.makeText(this, "房间不存在", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun guestName(): String = "手机客人" + (10..99).random()
}

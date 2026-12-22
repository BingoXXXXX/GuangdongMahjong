package com.bingoxxxxx.gdmahjong

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.view.WindowManager
import android.widget.EditText
import android.widget.Toast
import com.bingoxxxxx.gdmahjong.game.Cloud
import com.bingoxxxxx.gdmahjong.ui.MahjongView
import org.json.JSONObject

class MainActivity : Activity() {
    private var lobbyNet = true
    private var roomCode: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(
            WindowManager.LayoutParams.FLAG_FULLSCREEN,
            WindowManager.LayoutParams.FLAG_FULLSCREEN
        )
        showLobby()
    }

    private fun showLobby() {
        lobbyNet = true
        val opts = arrayOf("单机对战", "创建房间", "加入房间")
        AlertDialog.Builder(this)
            .setTitle("广东麻将 · 红中癞子")
            .setItems(opts) { _, i ->
                when (i) {
                    0 -> startView(0, null)
                    1 -> createRoom()
                    2 -> joinRoom()
                }
            }
            .setCancelable(false)
            .show()
    }

    private fun startView(role: Int, code: String?, guestSeat: Int = 2) {
        lobbyNet = false
        setContentView(MahjongView(this, role = role, roomCode = code, guestSeat = guestSeat))
    }

    private fun createRoom() {
        val code = (1000..9999).random().toString()
        Cloud.createRoom(code) { ok ->
            runOnUiThread {
                if (!lobbyNet) return@runOnUiThread
                if (ok) {
                    roomCode = code
                    waitForGuest(code)
                } else {
                    Toast.makeText(this, "创建失败 · 请检查网络", Toast.LENGTH_SHORT).show()
                    showLobby()
                }
            }
        }
    }

    private fun waitForGuest(code: String) {
        val dlg = AlertDialog.Builder(this)
            .setTitle("房间码 $code")
            .setMessage("等待好友加入…")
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
                if (code.length == 4) verifyRoom(code) else showLobby()
            }
            .setNegativeButton("取消") { _, _ -> showLobby() }
            .setCancelable(false)
            .show()
    }

    private fun verifyRoom(code: String) {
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
                                0 -> { Toast.makeText(this, "房间人已满（1主机+2客人）", Toast.LENGTH_SHORT).show(); showLobby() }
                                else -> { Toast.makeText(this, "房间不存在或已解散", Toast.LENGTH_SHORT).show(); showLobby() }
                            }
                        }
                    }
                } else {
                    Toast.makeText(this, "房间不存在", Toast.LENGTH_SHORT).show()
                    showLobby()
                }
            }
        }
    }

    private fun guestName(): String = "手机客人" + (10..99).random()
}

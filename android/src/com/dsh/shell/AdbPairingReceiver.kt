package com.dsh.shell

import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.AsyncTask

/** FR-SHK-3 · 配对通知按钮 / 通知栏 RemoteInput 回调（goAsync + 8.5s 有界后台配对）。 */
class AdbPairingReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            AdbPairingNotifier.ACTION_CANCEL -> LocalAdb.cancelPairing()
            AdbPairingNotifier.ACTION_CODE -> {
                val code = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(AdbPairingNotifier.KEY_CODE)?.toString()
                val port = intent.getIntExtra(AdbPairingNotifier.EXTRA_PORT, 0)
                val p = port.takeIf { it > 0 }
                val pending = goAsync()
                object : AsyncTask<Void?, Void?, Boolean>() {
                    override fun doInBackground(vararg nothing: Void?): Boolean {
                        return try { runCatching { LocalAdb.pair(code, p) }.isSuccess } catch (t: Throwable) { false }
                    }
                    override fun onPostExecute(ok: Boolean) { pending.finish() }
                }.execute()
            }
        }
    }
}

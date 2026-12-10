package dev.sexywallet.nfc

import android.app.Activity
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.IsoDep
import androidx.compose.runtime.staticCompositionLocalOf

sealed interface ScanState {
    data object Unsupported : ScanState
    data object NfcOff : ScanState
    data object Waiting : ScanState
    data object Reading : ScanState
    data class Done(val card: EmvCard) : ScanState
    data class Failed(val message: String) : ScanState
}

/**
 * Keeps NFC reader mode on while a screen asks for it, and only while the activity is resumed.
 */
class CardScanner(private val activity: Activity) {
    private val adapter: NfcAdapter? = NfcAdapter.getDefaultAdapter(activity)
    private var listener: ((ScanState) -> Unit)? = null
    private var resumed = false

    fun state(): ScanState = when {
        adapter == null -> ScanState.Unsupported
        !adapter.isEnabled -> ScanState.NfcOff
        else -> ScanState.Waiting
    }

    fun start(onState: (ScanState) -> Unit) {
        listener = onState
        onState(state())
        apply()
    }

    fun stop() {
        listener = null
        apply()
    }

    fun onResume() { resumed = true; listener?.invoke(state()); apply() }
    fun onPause() { resumed = false; apply() }

    private fun apply() {
        val a = adapter ?: return
        if (resumed && listener != null && a.isEnabled) {
            a.enableReaderMode(
                activity, ::onTag,
                NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK,
                null,
            )
        } else if (resumed) {
            a.disableReaderMode(activity)
        }
    }

    private fun onTag(tag: Tag) {
        val iso = IsoDep.get(tag)
        post(ScanState.Reading)
        if (iso == null) { post(ScanState.Failed("That isn't a bank card")); return }
        val result = runCatching { EmvReader.read(iso) }
        post(result.fold({ ScanState.Done(it) }, { ScanState.Failed(it.message ?: "Couldn't read the card, hold it still and try again") }))
    }

    private fun post(s: ScanState) = activity.runOnUiThread { listener?.invoke(s) }
}

val LocalCardScanner = staticCompositionLocalOf<CardScanner?> { null }

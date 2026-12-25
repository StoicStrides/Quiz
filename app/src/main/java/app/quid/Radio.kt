package app.quid

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.os.SystemClock
import android.util.Log
import app.quid.core.Handshake
import app.quid.core.Host
import app.quid.core.Pipe
import app.quid.core.Streams
import java.io.BufferedInputStream
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** A game that's close enough to join. [token] is the same for as long as the game is open. */
data class Found(val token: String, val number: Int, val title: String = "", val picture: Int = 0)

/** What a phone announces about its game. There's only room for 27 bytes. */
internal class Notice(val token: ByteArray, val number: Int, val picture: Int, title: String) {
    val title = Host.title(title)
    fun bytes(door: Int): ByteArray = byteArrayOf('Q'.code.toByte()) + token + number.toByte() + picture.toByte() + door.toByte() + title.trim().toByteArray()

    companion object {
        fun read(data: ByteArray): Pair<Notice, Int>? {
            if (data.size !in 7..27 || data[0] != 'Q'.code.toByte()) return null
            return Notice(data.copyOfRange(1, 4), data[4].toInt() and 0xff, data[5].toInt() and 0xff, String(data, 7, data.size - 7)) to (data[6].toInt() and 0xff)
        }
    }
}

/** Finds phones and connects them. Everything is called from, and reports to, the main thread. */
interface Radio {
    /** Announces a game, and hands over everyone who connects, until [rest]. */
    fun host(number: Int, title: String, picture: Int, onGuest: (Streams) -> Unit)
    fun look(onGames: (List<Found>) -> Unit)
    /** Stops looking, and connects to a game. Gives null if it doesn't work. */
    fun join(game: Found, onDone: (Streams?) -> Unit)
    fun rest()
}

/**
 * Bluetooth Low Energy, with no pairing and no internet permission. It works the way Filex does, except that one
 * phone goes on accepting others.
 *
 * All that's announced is the game's number, a random one that's made afresh for each game, so it can't be used to
 * recognise anyone, and the game's name and picture if the host gave it any. Players' names are only sent once the connection is
 * encrypted.
 */
@SuppressLint("MissingPermission") // The screens ask before anything here runs.
class BleRadio(context: Context, private val onProblem: (String?) -> Unit) : Radio {
    private class Heard(val device: BluetoothDevice, val door: Int, val found: Found, val at: Long)

    private val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
    private val main = Handler(Looper.getMainLooper())
    private var round = 0
    private var server: BluetoothServerSocket? = null
    private var advertising: AdvertiseCallback? = null
    private var scanning: ScanCallback? = null
    private val heard = LinkedHashMap<String, Heard>()
    private val scanStarts = ArrayDeque<Long>()

    override fun rest() {
        round++
        stopScan()
        stopAdvertising()
        server?.let { s -> thread(isDaemon = true) { runCatching { s.close() } } }
        server = null
    }

    private fun again(mine: Int, ms: Long, what: () -> Unit) {
        main.postDelayed({ if (mine == round) what() }, ms)
    }

    /** Runs [what] once Bluetooth is on, and tries again if it fails. */
    private fun whenOn(mine: Int, what: () -> Unit) {
        if (adapter?.isEnabled != true) {
            onProblem("Turn on Bluetooth so that the phones can find each other.")
            return again(mine, 1_500) { whenOn(mine, what) }
        }
        try {
            what()
            onProblem(null)
        } catch (e: Exception) {
            Log.w(TAG, "didn't start", e)
            onProblem("Bluetooth didn’t start. Trying again.")
            again(mine, 4_000) { whenOn(mine, what) }
        }
    }

    // --- Hosting ---

    override fun host(number: Int, title: String, picture: Int, onGuest: (Streams) -> Unit) {
        rest()
        open(round, Notice(Handshake.random(3), number, picture, title), onGuest)
    }

    private fun open(mine: Int, notice: Notice, onGuest: (Streams) -> Unit): Unit = whenOn(mine) {
        stopAdvertising()
        server?.let { runCatching { it.close() } }
        val s = adapter!!.listenUsingInsecureL2capChannel()
        server = s
        advertise(notice.bytes(s.psm))
        thread(name = "quid-accept", isDaemon = true) {
            while (true) {
                // Fails when the socket is closed, or when Bluetooth is turned off.
                val socket = runCatching { s.accept() }.getOrNull() ?: break
                main.post {
                    if (mine != round) return@post hangUp(socket)
                    onGuest(streams(socket))
                    // Some phones stop announcing once somebody has connected.
                    again(mine, 1_500) { if (server === s) runCatching { stopAdvertising(); advertise(notice.bytes(s.psm)) } }
                }
            }
            main.post { if (mine == round && server === s) again(mine, 1_500) { open(mine, notice, onGuest) } }
        }
    }

    private fun advertise(data: ByteArray) {
        val callback = object : AdvertiseCallback() {
            override fun onStartFailure(errorCode: Int) {
                Log.w(TAG, "advertising failed: $errorCode")
                if (errorCode != ADVERTISE_FAILED_ALREADY_STARTED) onProblem("This phone couldn’t announce the game (error $errorCode). Try turning Bluetooth off and on.")
            }
        }
        advertising = callback
        adapter!!.bluetoothLeAdvertiser.startAdvertising(
            AdvertiseSettings.Builder().setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH).setConnectable(true).setTimeout(0).build(),
            AdvertiseData.Builder().setIncludeDeviceName(false).addServiceUuid(SERVICE).build(),
            AdvertiseData.Builder().setIncludeDeviceName(false).addManufacturerData(NOBODY, data).build(),
            callback,
        )
    }

    private fun stopAdvertising() {
        advertising?.let { a -> runCatching { adapter?.bluetoothLeAdvertiser?.stopAdvertising(a) } }
        advertising = null
    }

    // --- Joining ---

    override fun look(onGames: (List<Found>) -> Unit) {
        rest()
        val mine = round
        heard.clear()
        var told: List<Found>? = null
        fun tell() {
            val now = SystemClock.elapsedRealtime()
            heard.values.removeAll { now - it.at > 9_000 }
            val games = heard.values.map { it.found }.sortedBy { it.number }
            if (games != told) onGames(games)
            told = games
        }
        fun keepTelling() {
            tell()
            again(mine, 1_000, ::keepTelling)
        }
        whenOn(mine) { scan(mine, ::tell) }
        keepTelling()
    }

    private fun scan(mine: Int, onHeard: () -> Unit) {
        // Android silently ignores an app that starts more than five scans in 30 seconds.
        val now = SystemClock.elapsedRealtime()
        while (scanStarts.isNotEmpty() && now - scanStarts.first() > 31_000) scanStarts.removeFirst()
        if (scanStarts.size >= 4) return again(mine, scanStarts.first() + 31_500 - now) { whenOn(mine) { scan(mine, onHeard) } }
        scanStarts.addLast(now)
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val (notice, door) = Notice.read(result.scanRecord?.getManufacturerSpecificData(NOBODY) ?: return) ?: return
                if (mine != round) return
                val found = Found(notice.token.joinToString("") { "%02x".format(it) }, notice.number, notice.title, notice.picture)
                heard[found.token] = Heard(result.device, door, found, SystemClock.elapsedRealtime())
                onHeard()
            }

            override fun onScanFailed(errorCode: Int) {
                Log.w(TAG, "scan failed: $errorCode")
                scanning = null
                again(mine, 5_000) { whenOn(mine) { scan(mine, onHeard) } }
            }
        }
        scanning = callback
        adapter!!.bluetoothLeScanner.startScan(
            listOf(ScanFilter.Builder().setServiceUuid(SERVICE).build()),
            ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),
            callback,
        )
    }

    private fun stopScan() {
        scanning?.let { s -> runCatching { adapter?.bluetoothLeScanner?.stopScan(s) } }
        scanning = null
    }

    override fun join(game: Found, onDone: (Streams?) -> Unit) {
        val at = heard[game.token]
        rest()
        val mine = round
        if (at == null) return onDone(null)
        thread(name = "quid-connect", isDaemon = true) {
            val socket = runCatching { at.device.createInsecureL2capChannel(at.door) }.getOrNull()
            val tooLong = Pipe.timer.schedule({ runCatching { socket?.close() } }, 12, TimeUnit.SECONDS)
            val ok = socket != null && runCatching { socket.connect() }.onFailure { Log.w(TAG, "connect failed", it) }.isSuccess
            tooLong.cancel(false)
            main.post {
                if (ok && mine == round) return@post onDone(streams(socket!!))
                socket?.let(::hangUp)
                if (mine == round) onDone(null)
            }
        }
    }

    private fun streams(socket: BluetoothSocket) =
        Streams(BufferedInputStream(socket.inputStream, 1 shl 13), socket.outputStream, socket::close)

    private fun hangUp(socket: BluetoothSocket) {
        thread(isDaemon = true) { runCatching { socket.close() } }
    }

    private companion object {
        const val TAG = "Quid"
        /** The number set aside for anyone who isn't a company. It leaves the most room for a name. */
        const val NOBODY = 0xffff
        val SERVICE: ParcelUuid = ParcelUuid.fromString("b1d6c3e4-52a7-4c1f-8e09-7f3a5c9d2e61")
    }
}

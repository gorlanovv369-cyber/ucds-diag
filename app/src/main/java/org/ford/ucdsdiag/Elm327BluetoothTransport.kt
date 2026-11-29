package org.ford.ucdsdiag

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

data class PairedBtDevice(
    val name: String,
    val mac: String
)

object BluetoothElmHelper {
    fun hasConnectPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun isBluetoothEnabled(context: Context): Boolean {
        val mgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        return mgr?.adapter?.isEnabled == true
    }

    @SuppressLint("MissingPermission")
    fun getPairedDevices(context: Context): List<PairedBtDevice> {
        if (!hasConnectPermission(context)) return emptyList()
        val mgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = mgr?.adapter ?: return emptyList()
        return adapter.bondedDevices
            .map { dev ->
                PairedBtDevice(
                    name = dev.name?.takeIf { it.isNotBlank() } ?: "BT Device",
                    mac = dev.address
                )
            }
            .sortedBy { it.name.lowercase() }
    }

    @SuppressLint("MissingPermission")
    fun findDeviceByMac(context: Context, mac: String): BluetoothDevice? {
        if (!hasConnectPermission(context)) return null
        val mgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = mgr?.adapter ?: return null
        if (!adapter.isEnabled) return null
        return adapter.bondedDevices.firstOrNull { it.address.equals(mac, ignoreCase = true) }
            ?: try {
                adapter.getRemoteDevice(mac)
            } catch (_: Exception) {
                null
            }
    }
}

class Elm327BluetoothTransport(
    private val device: BluetoothDevice,
    private val displayName: String
) : Elm327Base() {
    companion object {
        private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    }

    private var socket: BluetoothSocket? = null
    private var input: InputStream? = null
    private var output: OutputStream? = null

    override val adapterLabel: String = "BT ELM327 ($displayName)"

    @SuppressLint("MissingPermission")
    override fun open(): Boolean {
        val secure = try {
            val s = device.createRfcommSocketToServiceRecord(SPP_UUID)
            s.connect()
            s
        } catch (_: Exception) {
            null
        }

        val connected = secure ?: try {
            val s = device.createInsecureRfcommSocketToServiceRecord(SPP_UUID)
            s.connect()
            s
        } catch (_: Exception) {
            null
        } ?: return false

        socket = connected
        input = connected.inputStream
        output = connected.outputStream
        return true
    }

    override fun initPhysicalLink(onLog: (String) -> Unit): Boolean {
        for (attempt in 1..2) {
            val resp = sendCommand("ATI", timeoutMs = 1200)
            if (resp.contains("ELM", ignoreCase = true) ||
                resp.contains("OBD", ignoreCase = true) ||
                resp.contains("STN", ignoreCase = true) ||
                resp.contains("OK", ignoreCase = true)
            ) {
                val id = resp.lines().firstOrNull { it.isNotBlank() }?.trim() ?: "ELM327"
                onLog("1. $adapterLabel подключён ($id)")
                return true
            }
            Thread.sleep(150)
        }
        onLog("$adapterLabel: нет ответа на команду ATI.")
        return false
    }

    private fun drainInput() {
        val inp = input ?: return
        try {
            val buf = ByteArray(256)
            while (inp.available() > 0) {
                val read = inp.read(buf, 0, minOf(buf.size, inp.available()))
                if (read <= 0) break
            }
        } catch (_: Exception) {
        }
    }

    override fun sendCommand(command: String, timeoutMs: Int): String {
        val inp = input ?: return ""
        val out = output ?: return ""
        return try {
            drainInput()
            val tx = (command.trim() + "\r").toByteArray(Charsets.US_ASCII)
            out.write(tx)
            out.flush()

            val sb = StringBuilder()
            val buf = ByteArray(256)
            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline) {
                val avail = inp.available()
                if (avail > 0) {
                    val len = inp.read(buf, 0, minOf(buf.size, avail))
                    if (len > 0) {
                        sb.append(String(buf, 0, len, Charsets.ISO_8859_1))
                        if (sb.indexOf(">") >= 0) break
                    }
                } else {
                    Thread.sleep(10)
                }
            }
            sb.toString()
                .replace("\r", "\n")
                .replace(">", "")
                .trim()
        } catch (_: Exception) {
            ""
        }
    }

    override fun close() {
        try {
            input?.close()
        } catch (_: Exception) {
        }
        try {
            output?.close()
        } catch (_: Exception) {
        }
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        input = null
        output = null
        socket = null
    }
}

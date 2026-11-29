package org.ford.ucdsdiag

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

class Elm327BluetoothLink(
    private val btAdapter: BluetoothAdapter?,
    private val device: BluetoothDevice,
    displayName: String
) : Elm327Link {

    companion object {
        private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    }

    override val adapterName: String = "ELM327 BT ($displayName)"

    private var socket: BluetoothSocket? = null
    private var input: InputStream? = null
    private var output: OutputStream? = null

    @SuppressLint("MissingPermission")
    override fun open(): Boolean {
        try {
            btAdapter?.cancelDiscovery()
        } catch (_: Exception) {
        }

        val creators = listOf<() -> BluetoothSocket?>(
            { device.createRfcommSocketToServiceRecord(SPP_UUID) },
            { device.createInsecureRfcommSocketToServiceRecord(SPP_UUID) },
            {
                val m = device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
                m.invoke(device, 1) as? BluetoothSocket
            }
        )

        for (create in creators) {
            var candidate: BluetoothSocket? = null
            try {
                candidate = create() ?: continue
                candidate.connect()
                socket = candidate
                input = candidate.inputStream
                output = candidate.outputStream
                return true
            } catch (_: Exception) {
                try {
                    candidate?.close()
                } catch (_: Exception) {
                }
            }
        }
        return false
    }

    override fun setupPhysical(onLog: (String) -> Unit): Boolean {
        flushInput()
        for (attempt in 1..2) {
            val resp = sendCommand("ATI", timeoutMs = 1200)
            if (resp.contains("ELM", ignoreCase = true) ||
                resp.contains("OBD", ignoreCase = true) ||
                resp.contains("STN", ignoreCase = true) ||
                resp.contains("OK", ignoreCase = true)
            ) {
                val id = resp.lines().firstOrNull { it.isNotBlank() }?.trim() ?: "ELM327"
                onLog("1. $adapterName подключён ($id)")
                return true
            }
            Thread.sleep(200)
        }
        onLog("$adapterName открыт, но не ответил на ATI (проверь питание в OBD-II).")
        return false
    }

    private fun flushInput() {
        val inp = input ?: return
        try {
            val junk = ByteArray(256)
            var guard = 0
            while (guard < 10 && inp.available() > 0) {
                inp.read(junk, 0, minOf(junk.size, inp.available()))
                guard++
            }
        } catch (_: Exception) {
        }
    }

    override fun sendCommand(command: String, timeoutMs: Int): String {
        val inp = input ?: return ""
        val out = output ?: return ""
        try {
            flushInput()
            val tx = (command.trim() + "\r").toByteArray(Charsets.US_ASCII)
            out.write(tx)
            out.flush()

            val sb = StringBuilder()
            val buf = ByteArray(256)
            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline) {
                val avail = inp.available()
                if (avail > 0) {
                    val read = inp.read(buf, 0, minOf(buf.size, avail))
                    if (read > 0) {
                        sb.append(String(buf, 0, read, Charsets.ISO_8859_1))
                        if (sb.indexOf(">") >= 0) break
                    }
                } else {
                    Thread.sleep(15)
                }
            }
            return sb.toString().replace("\r", "\n").replace(">", "").trim()
        } catch (_: Exception) {
            return ""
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

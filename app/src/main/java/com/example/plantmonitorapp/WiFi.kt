package com.example.plantmonitorapp

import android.net.nsd.NsdServiceInfo
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.example.plantmonitorapp.SocketManager.packetChannel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket

enum class AwaitPacketState {
    WAIT_FOR_SOP,
    WAIT_EOP,
}

enum class DeviceConnectionSts(val code: Byte) {
    NOT_CONNECTED(0x00),
    DISCONNECTED(0x01),
    CONNECTING(0x02),
    RECONNECTING(0x03),
    CONNECTED(0x04),

    FAILED_TO_CONNECT(0x05),

    UNKNOWN(0x06); // received but cannot determine the status

    companion object {
        fun fromCode(code: Byte): DeviceConnectionSts? =
            entries.find { it.code == code }
    }
}

enum class ConnectionAliveSts
{
    NO_RSP,
    PING_SENT,
    AWAIT_RESPONSE,
    RSP_RECEIVED
}



object SocketManager: ViewModel()
{
    var socket: Socket? = null
    var connectionSts by mutableStateOf(DeviceConnectionSts.DISCONNECTED)
    var devicePingSts by mutableStateOf(ConnectionAliveSts.NO_RSP)
    var isActive = false  // indicates whether connection is active or not
    val packetChannel = Channel<MutableList<Byte>>(capacity = Channel.UNLIMITED)
    val txPacketCh = Channel<MutableList<Byte>>(capacity = Channel.UNLIMITED)
    val dashboardCh = Channel<MutableList<Byte>>(capacity = Channel.UNLIMITED)

    private var inputStreamCoroutine: Job? = null
    private var outputtreamCoroutine: Job? = null
    private var writer: OutputStream? = null
    private var reader: InputStream? = null


    private val pingResponse = Channel<Unit>()

    suspend fun ConnectToDevice(devInfo: NsdServiceInfo): DeviceConnectionSts
    {
        connectionSts = DeviceConnectionSts.CONNECTING

        if(Connect(devInfo.hostAddresses.first().toString(), devInfo.port))
        {
            connectionSts = DeviceConnectionSts.CONNECTED
            startReading()
            startOutStream()
            isConnectionAlive()
        }
        else
        {
            connectionSts = DeviceConnectionSts.FAILED_TO_CONNECT
        }

        return connectionSts
    }

    /***********************************************************************************************
     * Establishes a TCP connection to a remote server.
     *
     * This function switches to the [Dispatchers.IO] coroutine context to perform
     * a blocking socket connection. If the connection succeeds, the internal socket
     * reference is initialized and the connection is marked as active.
     *
     * @param ip The server IP address or host name. Any leading "/" will be removed
     *           before attempting to connect.
     * @param port The TCP port number on the server.
     * @return `true` if the connection was successfully established, `false` if an
     *         error occurred during connection.
     **********************************************************************************************/
    suspend fun Connect(ip: String, port: Int): Boolean
    {
        return withContext(Dispatchers.IO)
        {
            try {
                // Connect to the server
                socket = Socket(ip.removePrefix("/"), port)
                reader = socket?.getInputStream()
                writer = socket?.getOutputStream()
                isActive = true
                true
            } catch (e: Exception) {
                e.printStackTrace()
                false
            }
        }
    }

    /***********************************************************************************************
     * Asynchronously disconnects from the remote server.
     *
     * This function launches a coroutine on [Dispatchers.IO] to close the active
     * socket connection. If a connection is currently active, the socket is closed
     * and all internal connection and ping states are reset to their disconnected
     * values.
     *
     * Calling this function when no connection is active has no effect.
     **********************************************************************************************/
    fun Disconnect()
    {
        if(isActive)
        {
            inputStreamCoroutine?.cancel()
            outputtreamCoroutine?.cancel()
            inputStreamCoroutine = null
            outputtreamCoroutine = null
            socket?.close()
            // reset socket and its reader/writers to null to allow another assignment socket + input and output streams
            socket = null
            reader = null
            writer = null

            devicePingSts = ConnectionAliveSts.NO_RSP
            isActive = false
            println("isActive set: $isActive")
        }
    }

    /***********************************************************************************************
     * Starts asynchronously reading and decoding incoming data from the socket.
     *
     * This function launches a coroutine on [Dispatchers.IO] that continuously reads
     * bytes from the socket input stream while the connection is active. Incoming
     * data is processed using a simple state machine to detect packet boundaries,
     * identified by start-of-packet (SOP) and end-of-packet (EOP) markers.
     *
     * When a complete packet is received, the collected bytes are sent to
     * [packetChannel] for further processing. The read buffer is cleared and the
     * reader resets to wait for the next packet.
     *
     * Any I/O exceptions encountered during reading are caught and logged. The
     * reading loop terminates automatically when the connection becomes inactive.
     **********************************************************************************************/
    fun startReading()  {
        // stores byte extracted from input stream
        var byte: Byte = 0
        // stores bytes from input stream for processing
        val buffer = mutableListOf<Byte>()
        // stores packet read state
        var packetReadState = AwaitPacketState.WAIT_FOR_SOP

        inputStreamCoroutine = CoroutineScope(Dispatchers.IO).launch()
        {
            // also start coroutine to decode packets that will be reconstructed
            decodePacket()

            try {
                // connection active
                while (isActive) {
                    when (packetReadState)
                    {
                        AwaitPacketState.WAIT_FOR_SOP ->
                        {
                            // loop until no available bytes or state hasn't changed
                            while((reader!!.available() > 0) && (packetReadState == AwaitPacketState.WAIT_FOR_SOP))
                            {
                                if(reader!!.read().toByte() == SOP)
                                {
                                    packetReadState = AwaitPacketState.WAIT_EOP
                                }
                            }
                        }

                        AwaitPacketState.WAIT_EOP ->
                        {
                            while((reader!!.available() > 0) && (packetReadState == AwaitPacketState.WAIT_EOP))
                            {
                                byte = reader!!.read().toByte()
                                if(byte == EOP)
                                {
                                    packetChannel.send(buffer.toMutableList())
                                    buffer.clear()
                                    packetReadState = AwaitPacketState.WAIT_FOR_SOP
                                }
                                else
                                {
                                    buffer.add(byte)
                                }
                            }
                        }
                    }

                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    /***********************************************************************************************
     * Starts asynchronously decoding incoming packets from the packet channel.
     *
     * This function launches a coroutine on [Dispatchers.IO] that continuously
     * receives packets from [packetChannel] and then forwarded to [handlePacket] for
     * higher-level processing.
     *
     * Packet decoding continues until the channel is closed or the coroutine is
     * cancelled.
     **********************************************************************************************/
    fun decodePacket()
    {
        CoroutineScope(Dispatchers.IO).launch {
            for (packet in packetChannel) {
                for(i in 0 until  packet.size)
                {
                    // send to appropriate part of system for the packet to be utilised
                    println("Buf Bytes: ${packet[i]}")
                }
                handlePacket(packet)
            }
        }
    }

    /***********************************************************************************************
     * Decodes and processes a received communication packet.
     *
     * This function takes a packet with SOP and EOP removed, performs byte unstuffing,
     * and validates the packet using a checksum. Only packets that successfully pass all protocol
     * checks are processed further.
     *
     * Once validated, the packet type is determined from the message identifier and
     * routed to the appropriate subsystem.
     *
     * Packets with invalid framing, unstuffing errors, or checksum failures are
     * silently discarded.
     *
     * @param buffer A mutable list of bytes representing a raw received packet,
     *               including SOP and EOP markers.
     **********************************************************************************************/
    suspend fun handlePacket(buffer: MutableList<Byte>)
    {
        val byteBuf = buffer.toByteArray()
        var bufSize = buffer.size

        // unstuff packet and assign unstuffed packet length to bufSize
        bufSize = unstuffPacket(byteBuf, bufSize)

        // after unstuffing bufSize (size of packet indicator) also carries error coding so check must be made
        if(bufSize >= 0)
        {
            // checksum checks out
            if(calcChecksum(byteBuf, bufSize) == 0.toByte())
            {
                // Device sent ping response
                if(byteBuf[PacketByteId.CATEGORY.index].toInt() == Category.SYSTEM_STATUS.value &&
                    byteBuf[PacketByteId.CMD_ID.index].toInt() == SystemId.CONNECTION_PING.value &&
                    byteBuf[PacketByteId.MESSAGE_TYPE.index].toInt() == MessageType.RESPONSE.value
                )
                {
                    pingResponse.trySend(Unit)
                    // TODO - The only way to ensure that ping was received is to check each packet here. Needs improving in the future
                    XDevMessageBroker.inChannel.send(ConstructDeviceConnectionStatusPacket(
                        DeviceConnectionSts.CONNECTED.code
                    ).toMutableList())
                }
                else
                {
                    println("Sending Packet To In Channel")
                    XDevMessageBroker.inChannel.send(byteBuf.toMutableList())
                }
            }
        }
    }

    /***********************************************************************************************
     * Starts asynchronously transmitting outgoing packets to the socket.
     *
     * This function launches a coroutine on [Dispatchers.IO] that continuously
     * listens for packets on [txPacketCh] and writes them to the socket output
     * stream while the connection is active.
     *
     * Packet transmission stops automatically when the connection becomes
     * inactive or the coroutine is cancelled. Any I/O exceptions encountered
     * during writing are caught and logged.
     **********************************************************************************************/
    fun startOutStream()
    {
        outputtreamCoroutine = CoroutineScope(Dispatchers.IO).launch()
        {
            try {
                while (isActive) {
                    for (packet in txPacketCh) {
                        writer!!.write(packet.toByteArray())
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    /***********************************************************************************************
     * Checks whether the remote device is responsive.
     *
     * This function sends a connection-status request packet and suspends while
     * waiting for a response from the device. The request is transmitted via
     * [txPacketCh], and the function monitors [devicePingSts] for a response flag
     * update.
     *
     * The wait operation is bounded by a timeout. If a valid response is received
     * within the timeout window, the function returns `true`; otherwise, it returns
     * `false`.
     *
     * @return `true` if the device responds within the timeout period, `false` if
     *         the request times out or no response is received.
     **********************************************************************************************/
    suspend fun checkConnectionSts(): Boolean {
        // construct packet and send it to output stream
        txPacketCh.send(ConstructConnectionStatusPing().toMutableList())
        // wait response flag to change
        return withTimeoutOrNull(10_000) { // 10 seconds
            pingResponse.receive()
            true
        } ?: false
    }

    /***********************************************************************************************
     * Continuously monitors the connection health of the remote device.
     *
     * This function launches a coroutine on [Dispatchers.IO] that periodically
     * sends connection-status requests to verify that the device remains
     * responsive. Successful responses reset the retry cycle and schedule the
     * next health check after a fixed delay.
     *
     * If the device fails to respond, the function retries the check up to a
     * defined number of attempts. When the retry limit is exceeded, the
     * connection is considered lost and [Disconnect] is invoked.
     *
     * Monitoring continues while the connection is active or until the coroutine
     * is cancelled.
     **********************************************************************************************/
    fun isConnectionAlive() = CoroutineScope(Dispatchers.IO).launch()
    {
        var retryCnt = 0

        while(isActive)
        {
            if(retryCnt < 3)
            {
                if(!checkConnectionSts())
                {
                    XDevMessageBroker.inChannel.send(ConstructDeviceConnectionStatusPacket(
                        DeviceConnectionSts.RECONNECTING.code
                    ).toMutableList())
                    retryCnt++
                }
                else
                {
                    retryCnt = 0
                    println("Ping Received")
                }

                // send another request 5 seconds from now
                delay(5000)
            }
            else
            {
                XDevMessageBroker.inChannel.send(ConstructDeviceConnectionStatusPacket(
                    DeviceConnectionSts.DISCONNECTED.code
                ).toMutableList())
                Disconnect()
            }
        }
    }

    /***********************************************************************************************
     * Specifies whether the application is still connected to the device.
     *
     * @return true if connection is still active, false otherwise/
     **********************************************************************************************/
    fun isConnectionActive(): Boolean
    {
        var connectionActive = false

        if(isActive)
        {
            connectionActive = true
        }

        println("isActive: $isActive")
        return connectionActive
    }
}
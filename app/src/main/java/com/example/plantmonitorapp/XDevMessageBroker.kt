package com.example.plantmonitorapp

import com.example.plantmonitorapp.SocketManager.dashboardCh
import com.example.plantmonitorapp.SocketManager.devicePingSts
import com.example.plantmonitorapp.SocketManager.isActive
import com.example.plantmonitorapp.SocketManager.packetChannel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import java.net.Socket
import kotlin.Byte
import kotlin.collections.mutableListOf

enum class CrossDevicePackets(val id: Int) {

    XDEVMSG_RSP_CONNECT_STS(103),
    XDEVMSG_START(0),
    XDEVMSG_CONNECT_STATUS(XDEVMSG_START.id),
    XDEVMSG_TEMP_DATA_REQ(1),
    XDEVMSG_LIVE_TEMP_DATA(2),
    XDEVMSG_MAX_TEMP_DATA(3),
    XDEVMSG_MIN_TEMP_DATA(4),
    XDEVMSG_HUM_DATA_REQ(5),
    XDEVMSG_LIVE_HUM_DATA(6),
    XDEVMSG_MAX_HUM_DATA(7),
    XDEVMSG_MIN_HUM_DATA(8),
    XDEVMSG_SOILM1_DATA_REQ(9),
    XDEVMSG_LIVE_SOILM1_DATA(10),
    XDEVMSG_MAX_SOILM1_DATA(11),
    XDEVMSG_MIN_SOILM1_DATA(12),
    XDEVMSG_SOILM2_DATA_REQ(13),
    XDEVMSG_LIVE_SOILM2_DATA(14),
    XDEVMSG_MAX_SOILM2_DATA(15),
    XDEVMSG_MIN_SOILM2_DATA(16),
    XDEVMSG_TEMP_THRSH_DAT_REQ(17),
    XDEVMSG_TEMP_THRSH_DAT(18),
    XDEVMSG_MAX_T_ACT_IMP_TH(19),
    XDEVMSG_MAX_T_ACT_TRIG_TH(20),
    XDEVMSG_MIN_T_ACT_IMP_TH(21),
    XDEVMSG_MIN_T_ACT_TRIG_TH(22),
    XDEVMSG_MAX_H_ACT_IMP_TH(23),
    XDEVMSG_MAX_H_ACT_TRIG_TH(24),
    XDEVMSG_MIN_H_ACT_IMP_TH(25),
    XDEVMSG_MIN_H_ACT_TRIG_TH(26),
    XDEVMSG_MAX_SM1_ACT_IMP_TH(27),
    XDEVMSG_MAX_SM1_ACT_TRIG_TH(28),
    XDEVMSG_MIN_SM1_ACT_IMP_TH(29),
    XDEVMSG_MIN_SM1_ACT_TRIG_TH (30),
    XDEVMSG_RECURR_EVNT_REQUEST(31),
    XDEVMSG_ENV_METRICS(32),
    XDEVMSG_SETTINGS_UPDATE(33),
    XDEVMSG_GET_TEMP_SETTINGS(34),
    XDEVMSG_GET_TEMP_SETTINGS_REPLY(35),
    XDEVMSG_GET_ENV_THRESHOLDS(36),
    XDEVMSG_ENV_THRESHOLDS_REPLY(37);


    companion object {
        private val map = CrossDevicePackets.entries.associateBy { it.id }
        fun fromId(id: Int): CrossDevicePackets? = map[id]
    }


}

enum class OutCommands(val id: Int)
{
    OUTCMD_DEVICE_DASHBOARD_DATA_ENABLE(0),
    OUTCMD_DEVICE_DASHBOARD_DATA_DISABLE(1),
    OUTCMD_REQUEST_ENV_THRESHOLDS(2),
    OUTCMD_REQUEST_TEMP_SETTINGS(3),
    OUTCMD_SET_TEMP_SETTINGS(4);

    companion object {
        private val map = OutCommands.entries.associateBy { it.id }
        fun fromId(id: Int): OutCommands? = map[id]
    }
}

/***************************************************************************************************
 * Represents all message types emitted by the communication layer after
 * decoding incoming packets.
 *
 * This sealed class defines a strongly-typed hierarchy of domain messages
 * used to transport environmental metric and threshold data through the
 * application. Each subclass represents a specific category of decoded data.
 *
 * Using a sealed class ensures exhaustive `when` expressions when handling
 * broker messages and provides type safety across the messaging pipeline.
 **************************************************************************************************/
sealed class BrokerMessage
{
    data class EnvMetricTemp(val current: Float,
                             val high: Float,
                             val low: Float) : BrokerMessage()

    data class EnvMetricHum(val current: Float,
                            val high: Float,
                            val low: Float) : BrokerMessage()

    data class EnvMetricSoilM1(val current: UShort,
                               val high: UShort,
                               val low: UShort) : BrokerMessage()

    data class EnvMetricSoilM2(val current: UShort,
                               val high: UShort,
                               val low: UShort) : BrokerMessage()

    data class EnvThresholdsTemp(val maxThAct: Float,
                                 val maxThImp: Float,
                                 val minThAct: Float,
                                 val minThImp: Float) : BrokerMessage()

    data class EnvThresholdsHum(val maxThAct: Float,
                                 val maxThImp: Float,
                                 val minThAct: Float,
                                 val minThImp: Float) : BrokerMessage()

    data class EnvThresholdsMoisture1(val maxThAct: UShort,
                                      val maxThImp: UShort,
                                      val minThAct: UShort,
                                      val minThImp: UShort) : BrokerMessage()

    data class EnvThresholdsMoisture2(val maxThAct: UShort,
                                      val maxThImp: UShort,
                                      val minThAct: UShort,
                                      val minThImp: UShort) : BrokerMessage()

    data class TempSettings(val maxThAct: Float,
                            val maxThImp: Float,
                            val minThAct: Float,
                            val minThImp: Float) : BrokerMessage()

    object TempSettingsSetAck : BrokerMessage()

    data class DeviceConnectionStatus(val status: DeviceConnectionSts?) : BrokerMessage()

    data class Esp32ConnectToWifiStatus(val status: Boolean) : BrokerMessage()
}

object XDevMessageBroker
{
    private val  _messages = MutableSharedFlow<BrokerMessage>(0, 64)
    val messages = _messages.asSharedFlow()
    val outChannel = Channel<MutableList<Byte>>(capacity = Channel.UNLIMITED)
    val inChannel = Channel<MutableList<Byte>>(capacity = Channel.UNLIMITED)

    var processingChannels: Job? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /***************************************************************************************************
     * Starts the background coroutines responsible for processing incoming and
     * outgoing communication channels.
     *
     * Two coroutines are launched on the `Dispatchers.IO` dispatcher:
     * - One coroutine continuously processes outgoing messages.
     * - One coroutine continuously processes incoming messages.
     *
     * These coroutines execute independently and run concurrently with the
     * calling thread.
     *
     * Note: This function does not retain references to the launched coroutines
     * and therefore cannot directly monitor, cancel, or await their completion.
     **************************************************************************************************/
    suspend fun initChannels()
    {
        closeChannels()
        drain(inChannel)
        drain(outChannel)
        processingChannels = scope.launch {
            launch { processIncoming() }
            launch { processOutgoing() }
        }

    }

    suspend fun closeChannels()
    {
        processingChannels?.cancelAndJoin()
        processingChannels = null
    }

    private fun drain(ch: Channel<MutableList<Byte>>) {
        while (ch.tryReceive().isSuccess) { /* discard stale packets */ }
    }

    /***************************************************************************************************
     * Processes outgoing commands received from the outbound command channel.
     *
     * This coroutine continuously consumes commands from `outChannel` and
     * translates them into protocol packets that are forwarded to the transmit
     * packet channel for delivery.
     *
     * For each recognized command, the appropriate packet is constructed and
     * sent to `SocketManager.txPacketCh`. Unrecognized commands are ignored.
     *
     * This function suspends while waiting for commands to become available and
     * while sending packets to the transmit channel.
     **************************************************************************************************/
    private suspend fun processOutgoing()  {
        for (packet in outChannel)  {

            when(OutCommands.fromId(packet[0].toInt()))
            {
                OutCommands.OUTCMD_DEVICE_DASHBOARD_DATA_ENABLE -> {
                    SocketManager.txPacketCh.send(
                        ConstructEnablePeriodicEnvUpdates(
                            RecurrentEventId.RECURR_EVNT_ENV_METRICS_XDEV.id,
                            true).toMutableList()
                    )
                }

                OutCommands.OUTCMD_DEVICE_DASHBOARD_DATA_DISABLE -> {
                    SocketManager.txPacketCh.send(
                        ConstructEnablePeriodicEnvUpdates(
                            RecurrentEventId.RECURR_EVNT_ENV_METRICS_XDEV.id,
                            false).toMutableList()
                    )
                }

                OutCommands.OUTCMD_REQUEST_ENV_THRESHOLDS ->
                {
                    SocketManager.txPacketCh.send(ConstructEnvThresholdsRequest().toMutableList())
                }

                OutCommands.OUTCMD_REQUEST_TEMP_SETTINGS ->
                {
                    SocketManager.txPacketCh.send(ConstructTempSettingsRequest().toMutableList())
                }

                OutCommands.OUTCMD_SET_TEMP_SETTINGS ->
                {
                    // bytes after the 4 byte command id are the payload
                    SocketManager.txPacketCh.send(
                        ConstructSetTempSettings(packet.subList(4, packet.size)).toMutableList())
                }

                else -> {}
            }
        }
    }

    /***************************************************************************************************
     * Processes incoming packets received from the inbound packet channel.
     *
     * This coroutine continuously consumes packets from `inChannel`, determines
     * the packet type from the packet identifier, and dispatches the packet to
     * the appropriate handler.
     *
     * This function suspends while waiting for packets to become available from
     * the channel.
     *
     * Processing continues until `inChannel` is closed or the coroutine is
     * cancelled.
     **************************************************************************************************/
    private suspend fun processIncoming() {
        for (packet in inChannel) {

            println("Message Type: ${packet[PacketByteId.MESSAGE_TYPE.index]}")
            println("Category: ${packet[PacketByteId.CATEGORY.index]}")
            println("ID: ${packet[PacketByteId.CMD_ID.index]}")

            when(packet[PacketByteId.MESSAGE_TYPE.index])
            {
                MessageType.RESPONSE.value.toByte(),
                MessageType.SET_ACK_RESPONSE.value.toByte() -> {processResponseTypes(packet)}

                MessageType.GET.value.toByte() -> Unit
                MessageType.SET.value.toByte() -> Unit
                MessageType.SET_ACK.value.toByte() -> Unit
            }

        }
    }

    private suspend fun processResponseTypes(packet: MutableList<Byte>)
    {
        when(packet[PacketByteId.CATEGORY.index])
        {
            Category.SYSTEM_STATUS.value.toByte() -> {processSystemStatusCategory(packet)}
            Category.SENSOR_READINGS.value.toByte() -> {processSensorReadingCategory(packet)}
            Category.SETTINGS.value.toByte() -> {processSettingsCategory(packet)}
        }
    }

    private suspend fun processSystemStatusCategory(packet: MutableList<Byte>)
    {
        when(packet[PacketByteId.CMD_ID.index])
        {
            SystemId.CONNECTION_PING.value.toByte() -> {
                _messages.emit(BrokerMessage.DeviceConnectionStatus(
                DeviceConnectionSts.fromCode(packet[PacketByteId.PAYLOAD.index])
            ))}

            SystemId.ESP32_CONNECT_TO_WIFI_ACK.value.toByte() -> {
                if(packet[PacketByteId.PAYLOAD.index] == 7.toByte())
                {
                    _messages.emit(BrokerMessage.Esp32ConnectToWifiStatus(true))
                }
                else
                {
                    _messages.emit(BrokerMessage.Esp32ConnectToWifiStatus(false))
                }
            }
        }
    }

    private suspend fun processSensorReadingCategory(packet: MutableList<Byte>)
    {
        when(packet[PacketByteId.CMD_ID.index])
        {
            SensorReadingsId.PERIODIC_ENV_UPDATES_DATA.value.toByte() -> {unpackEnvMetrics(packet)}
        }
    }

    private suspend fun processSettingsCategory(packet: MutableList<Byte>)
    {
        when(packet[PacketByteId.CMD_ID.index])
        {
            SettingsId.ENV_THRESHOLDS.value.toByte() -> {unpackEnvThresholds(packet)}
            SettingsId.TEMP_SETTINGS.value.toByte() -> {
                if(packet[PacketByteId.MESSAGE_TYPE.index] == MessageType.SET_ACK_RESPONSE.value.toByte())
                {
                    _messages.emit(BrokerMessage.TempSettingsSetAck)
                }
                else
                {
                    unpackTempSettings(packet)
                }
            }
        }
    }


    /***************************************************************************************************
     * Unpacks environmental metrics from a received packet and publishes the
     * decoded values to the message stream.
     *
     * The packet payload is expected to contain:
     * - Temperature metrics (current, high, and low values).
     * - Humidity metrics (current, high, and low values).
     * - Soil moisture sensor 1 metrics (current, high, and low values).
     * - Soil moisture sensor 2 metrics (current, high, and low values).
     *
     * Temperature and humidity values are decoded as floating-point numbers,
     * while soil moisture values are decoded as unsigned 16-bit integers.
     *
     * Each metric group is converted into a corresponding `BrokerMessage`
     * instance and emitted to `_messages` for downstream consumers.
     *
     * Note: This function assumes that `msg` contains a valid environmental
     * metrics packet and that all expected fields are present at their defined
     * byte offsets.
     *
     * @param msg The packet containing encoded environmental metrics data.
     **************************************************************************************************/
    suspend fun unpackEnvMetrics(msg: MutableList<Byte>)
    {
        val tempDataMsg = BrokerMessage.EnvMetricTemp(
            current = bytesToFloat(msg, PacketByteId.PAYLOAD.index),
            high = bytesToFloat(msg, 11),
            low = bytesToFloat(msg, 15)
        )
        _messages.emit(tempDataMsg)

        val humDataMsg = BrokerMessage.EnvMetricHum(
            current = bytesToFloat(msg, 19),
            high = bytesToFloat(msg, 23),
            low = bytesToFloat(msg, 27)
        )
        _messages.emit(humDataMsg)

        val soilM1Msg = BrokerMessage.EnvMetricSoilM1(
            current = bytesToUshort(msg, 31),
            high =  bytesToUshort(msg, 33),
            low = bytesToUshort(msg, 35)
        )
        _messages.emit(soilM1Msg)

        val soilM2Msg = BrokerMessage.EnvMetricSoilM2(
            current = bytesToUshort(msg, 37),
            high =  bytesToUshort(msg, 39),
            low = bytesToUshort(msg, 41)
        )
        _messages.emit(soilM2Msg)
    }

    /***************************************************************************************************
     * Unpacks environmental threshold values from a received packet and publishes
     * the decoded thresholds to the message stream.
     *
     * The packet payload is expected to contain threshold information for:
     * - Temperature.
     * - Humidity.
     * - Soil moisture sensor 1.
     * - Soil moisture sensor 2.
     *
     * Each threshold group contains:
     * - Maximum active threshold.
     * - Maximum implemented threshold.
     * - Minimum active threshold.
     * - Minimum implemented threshold.
     *
     * Temperature and humidity thresholds are decoded as floating-point values,
     * while soil moisture thresholds are decoded as unsigned 16-bit integers.
     *
     * Each decoded threshold group is converted into a corresponding
     * `BrokerMessage` instance and emitted to `_messages` for downstream
     * consumers.
     *
     * Note: This function assumes that `msg` contains a valid environmental
     * thresholds packet and that all expected fields are present at their
     * protocol-defined byte offsets.
     *
     * @param msg The packet containing encoded environmental threshold data.
     **************************************************************************************************/
    suspend fun unpackEnvThresholds(msg: MutableList<Byte>)
    {
        val tempThresholds = BrokerMessage.EnvThresholdsTemp(
            maxThAct = bytesToFloat(msg, PacketByteId.PAYLOAD.index),
            maxThImp = bytesToFloat(msg, 11),
            minThAct = bytesToFloat(msg, 15),
            minThImp = bytesToFloat(msg, 19))
        _messages.emit(tempThresholds)

        val humThresholds = BrokerMessage.EnvThresholdsHum(
            maxThAct = bytesToFloat(msg, 23),
            maxThImp = bytesToFloat(msg, 27),
            minThAct = bytesToFloat(msg, 31),
            minThImp = bytesToFloat(msg, 35))
        _messages.emit(humThresholds)

        val soilMoisture1Thresholds = BrokerMessage.EnvThresholdsMoisture1(
            maxThAct = bytesToUshort(msg, 39),
            maxThImp = bytesToUshort(msg, 43),
            minThAct = bytesToUshort(msg, 47),
            minThImp = bytesToUshort(msg, 51))
        _messages.emit(soilMoisture1Thresholds)

        val soilMoisture2Thresholds = BrokerMessage.EnvThresholdsMoisture2(
            maxThAct = bytesToUshort(msg, 55),
            maxThImp = bytesToUshort(msg, 59),
            minThAct = bytesToUshort(msg, 63),
            minThImp = bytesToUshort(msg, 67))
        _messages.emit(soilMoisture2Thresholds)
    }

    /***************************************************************************************************
     * Unpacks temperature settings from a received packet and publishes the
     * decoded values to the message stream.
     *
     * The packet payload is expected to contain:
     * - Upper temperature action trigger threshold.
     * - Upper temperature action impede threshold.
     * - Lower temperature action trigger threshold.
     * - Lower temperature action impede threshold.
     *
     * All values are decoded as floating-point numbers.
     *
     * Note: This function assumes that `msg` contains a valid temperature
     * settings packet and that all expected fields are present at their
     * protocol-defined byte offsets.
     *
     * @param msg The packet containing encoded temperature settings data.
     **************************************************************************************************/
    suspend fun unpackTempSettings(msg: MutableList<Byte>)
    {
        val tempSettings = BrokerMessage.TempSettings(
            maxThAct = bytesToFloat(msg, PacketByteId.PAYLOAD.index),
            maxThImp = bytesToFloat(msg, 11),
            minThAct = bytesToFloat(msg, 15),
            minThImp = bytesToFloat(msg, 19))
        _messages.emit(tempSettings)
    }

    /***************************************************************************************************
     * Converts four bytes from a packet into a 32-bit floating-point value.
     *
     * Four consecutive bytes beginning at the specified index are interpreted as
     * an IEEE 754 single-precision floating-point value encoded in little-endian
     * byte order.
     *
     * Note: This function assumes that at least four bytes are available starting
     * at `idx`. No bounds checking is performed.
     *
     * @param msg The packet containing the encoded floating-point value.
     * @param idx The index of the first byte of the 32-bit value.
     * @return The decoded floating-point value.
     **************************************************************************************************/
    fun bytesToFloat(msg: MutableList<Byte>, idx: Int): Float
    {
        val data32 = (msg[idx].toInt() and 0xFF)         or
                ((msg[idx + 1].toInt() and 0xFF) shl 8)  or
                ((msg[idx + 2].toInt() and 0xFF) shl 16) or
                ((msg[idx + 3].toInt() and 0xFF) shl 24)
        return Float.fromBits(data32)
    }

    /***************************************************************************************************
     * Converts two bytes from a packet into an unsigned 16-bit integer.
     *
     * Two consecutive bytes beginning at the specified index are interpreted as
     * an unsigned 16-bit value encoded in little-endian byte order.
     *
     * Note: This function assumes that at least two bytes are available starting
     * at `idx`. No bounds checking is performed.
     *
     * @param msg The packet containing the encoded unsigned 16-bit value.
     * @param idx The index of the first byte of the 16-bit value.
     * @return The decoded unsigned 16-bit integer.
     **************************************************************************************************/
    fun bytesToUshort(msg: MutableList<Byte>, idx: Int): UShort
    {
        val data16 = (msg[idx].toInt() and 0xFF) or ((msg[idx + 1].toInt() and 0xFF) shl 8)
        return data16.toUShort()
    }

    fun constructParameterlessRequest(outRequest: Int): MutableList<Byte>
    {
        val request = mutableListOf<Byte>()
        request.addAll(0, IntToList(outRequest))
        return request
    }

    }

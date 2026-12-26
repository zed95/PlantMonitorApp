package com.example.plantmonitorapp
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.plantmonitorapp.ui.theme.BackgroundGrey
import com.example.plantmonitorapp.ui.theme.CustomSilver
import com.example.plantmonitorapp.ui.theme.ElevatedGrey
import com.google.android.material.progressindicator.CircularProgressIndicator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.sql.Connection

@Composable
fun DeviceDashboard(connectionViewModel: ConnectionViewModel, deviceName: String)
{
    val navController = rememberNavController()

    LaunchedEffect(Unit) {
        println("Opening Channels")
        connectionViewModel.openCommsChannels()
    }

    DisposableEffect(Unit) {

        onDispose {
            connectionViewModel.deviceDisconnect()
        }
    }

    Column(
        modifier = Modifier.fillMaxSize()
    ) {
        DeviceConnectionStatusBar(deviceName, connectionViewModel)

        NavHost(navController = navController, startDestination = "EnvironmentalInfoOverview",
            modifier = Modifier.weight(1f),
            enterTransition = { slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Start, tween(400)) },
            exitTransition = { slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.Start, tween(400)) },
            popEnterTransition = { slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.End, tween(400)) },
            popExitTransition = { slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.End, tween(400)) })
        {


            composable("EnvironmentalInfoOverview")
            {
                EnvironmentalInfoOverview(navController)
            }

            composable("TemperatureSettings")
            {
                TemperatureSettingsScreen()
            }
        }
    }
}

@Composable
fun EnvironmentalInfoOverview(navController: NavController,
                              dashboardViewModel: DeviceDashboardViewModel = viewModel())
{
    val ventilation by dashboardViewModel.ventilation.collectAsStateWithLifecycle()

    // connect to device selected
    LaunchedEffect(Unit)
    {
        println("Initialise Env Overview")
        dashboardViewModel.initialise()
        dashboardViewModel.requestDashboardInfo()
    }

    // This places the button in the center of the screen
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BackgroundGrey)
            .padding(horizontal = 8.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        dashboardViewModel.temp.ElementImplement(onClick = {navController.navigate("TemperatureSettings")})
        dashboardViewModel.hum.ElementImplement(onClick = {navController.navigate("TemperatureSettings")})
        dashboardViewModel.moist1.ElementImplement(onClick = {navController.navigate("TemperatureSettings")})
        dashboardViewModel.moist2.ElementImplement(onClick = {navController.navigate("TemperatureSettings")})
        VentilationCard(data = ventilation,
                        onFanSpeedCommitted = {finalValue ->
                            dashboardViewModel.onUpdateFanSpeed(finalValue)},
                        onClick = {navController.navigate("TemperatureSettings")})
    }
}

class EnvInfoElement<T>(private val title: String,
                     private val icon: ImageVector,
                     private val iconColor: Color,
                     private val units: String,
)
{

    private var currentVal = mutableStateOf<T?>(null)
    private var maxVal = mutableStateOf<T?>(null)
    private var minVal = mutableStateOf<T?>(null)

    private var maxThImp = mutableStateOf<T?>(null)
    private var maxThAct = mutableStateOf<T?>(null)
    private var minThImp = mutableStateOf<T?>(null)
    private var minThAct = mutableStateOf<T?>(null)

    @Composable
    fun ElementImplement(onClick: () -> Unit)
    {
        ElevatedCard(
            onClick = onClick,
            shape = RoundedCornerShape(10.dp),
            elevation = CardDefaults.cardElevation(2.dp),
            colors = CardDefaults.elevatedCardColors(containerColor = ElevatedGrey),
            modifier = Modifier.fillMaxWidth(1.0f)
        )
        {
            Row(modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically)
            {
                Icon(
                    imageVector = icon,
                    contentDescription = "Environmental Symbol",
                    tint = iconColor,
                    modifier = Modifier.size(40.dp)
                )

                Spacer(modifier = Modifier.width(16.dp))

                // Title and value representing current environmental metric
                Column(modifier = Modifier.weight(1f))
                {
                    Text(
                        text = title,
                        color = CustomSilver,
                        style = MaterialTheme.typography.titleSmall
                    )
                    Spacer(modifier = Modifier.height(4.dp))   // spacing between texts
                    Text(
                        text = (
                            when(val v = currentVal.value)
                            {
                                null -> {"--"}
                                is Float -> {"%.2f".format(currentVal.value) + units}
                                else -> {"${currentVal.value}$units"}
                            }),

                        color = CustomSilver,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                // Upper and lower thresholds
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically)
                    {
                        Icon(
                            imageVector = Icons.Filled.ArrowUpward,
                            contentDescription = "Upper threshold",
                            tint = iconColor,
                            modifier = Modifier
                                .size(15.dp)
                        )

                        Spacer(modifier = Modifier.width(4.dp))

                        Text(
                            text = (
                                    when(val v = maxThAct.value)
                                    {
                                        null -> {"--"}
                                        is Float -> {"%.2f".format(v) + units}
                                        else -> {"${v}$units"}
                                    }),

                            color = CustomSilver,
                            fontSize = 15.sp,
                        )
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    Row(verticalAlignment = Alignment.CenterVertically)
                    {
                        Icon(
                            imageVector = Icons.Filled.ArrowDownward,
                            contentDescription = "Lower threshold",
                            tint = iconColor,
                            modifier = Modifier
                                .size(15.dp)
                        )

                        Spacer(modifier = Modifier.width(4.dp))

                        Text(
                            text = (
                                    when(val v = minThAct.value)
                                    {
                                        null -> {"--"}
                                        is Float -> {"%.2f".format(v) + units}
                                        else -> {"${v}$units"}
                                    }),

                            color = CustomSilver,
                            fontSize = 15.sp,
                        )
                    }
                }

                NavigationTriangle(modifier = Modifier.size(32.dp))
            }
        }
    }

    fun updateEnvMetrics(current: T, max: T, min: T)
    {
        currentVal.value = current
        maxVal.value = max
        minVal.value = min
    }

    fun updateThresholds(maxAct: T, maxImp: T, minAct: T, minImp: T)
    {
        maxThAct.value = maxAct
        maxThImp.value = maxImp
        minThAct.value = minAct
        minThImp.value = minImp
    }


}

data class Ventilation(
    val fanSpeed: Float,
    val onTime: Int,
    val offTime: Int,
    val onOffState: Boolean
)
{
    fun withFanSpeedUpdated(speed: Float):     Ventilation = copy(fanSpeed = speed)
    fun withOnTimeUpdated(time: Int):          Ventilation = copy(onTime = time)
    fun withOffTimeUpdated(time: Int):         Ventilation = copy(offTime = time)
    fun withOnOffStateUpdated(state: Boolean): Ventilation = copy(onOffState = state)
}


@Composable
fun VentilationSlider(volume: Float,
                      onVolumeCommitted: (Float) -> Unit,
                      onLiveValueChange: ((Float) -> Unit)? = null) // Optional: if parent needs live updates while dragging
{
    // Local state keeps dragging smooth and responsive
    var sliderPosition by remember { mutableFloatStateOf(volume) }
    var isDragging by remember { mutableStateOf(false) }

    // Updates the slider whenever external data loads/changes (unless user is dragging)
    LaunchedEffect(volume) {
        if (!isDragging) {
            sliderPosition = volume
        }
    }

    Slider(
        value = sliderPosition,
        onValueChange = { newValue ->
            isDragging = true
            sliderPosition = newValue
            onLiveValueChange?.invoke(newValue)
        },
        onValueChangeFinished = {
            isDragging = false
            onVolumeCommitted(sliderPosition)
        },
        colors = SliderDefaults.colors(
            thumbColor = MaterialTheme.colorScheme.secondary,
            activeTrackColor = MaterialTheme.colorScheme.secondary,
            inactiveTrackColor = MaterialTheme.colorScheme.secondaryContainer,
        ),

        valueRange = 0f..100f
    )
    Text(text = "Speed: ${"%.0f".format(sliderPosition)}%",
        color = CustomSilver)
}

@Composable
fun VentilationCard(data: Ventilation,
                    onFanSpeedCommitted: (Float) -> Unit,
                    onClick: () -> Unit,
                    onLiveValueChange: ((Float) -> Unit)? = null)
{
    ElevatedCard(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        elevation = CardDefaults.cardElevation(2.dp),
        colors = CardDefaults.elevatedCardColors(containerColor = ElevatedGrey),
        modifier = Modifier.fillMaxWidth(1.0f)
    )
    {
        Row(modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically)
        {
            Icon(
                imageVector = ImageVector.vectorResource(id = R.drawable.ic_mode_fan),
                contentDescription = "Environmental Symbol",
                tint = CustomSilver,
                modifier = Modifier.size(40.dp)
            )

            Spacer(modifier = Modifier.width(16.dp))

            // Title and value representing current environmental metric
            Column(modifier = Modifier.weight(1f))
            {
                Text(
                    text = "Ventilation",
                    color = CustomSilver,
                    style = MaterialTheme.typography.titleSmall
                )
                Spacer(modifier = Modifier.height(4.dp))   // spacing between texts
                VentilationSlider(data.fanSpeed,
                    onFanSpeedCommitted,
                                        onLiveValueChange)
            }

            Column {
                // On Time
                Row(verticalAlignment = Alignment.CenterVertically)
                {
                    Icon(
                        imageVector = ImageVector.vectorResource(id = R.drawable.ic_fan_on),
                        contentDescription = "On Time Icon",
                        tint = CustomSilver,
                        modifier = Modifier
                            .size(15.dp)
                    )

                    Spacer(modifier = Modifier.width(4.dp))

                    Text(
                        text = ("${data.onTime}s"),
                        color = CustomSilver,
                        fontSize = 15.sp,
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                // Off Time
                Row(verticalAlignment = Alignment.CenterVertically)
                {
                    Icon(
                        imageVector = ImageVector.vectorResource(id = R.drawable.ic_fan_off),
                        contentDescription = "Off Time Icon",
                        tint = CustomSilver,
                        modifier = Modifier
                            .size(15.dp)
                    )

                    Spacer(modifier = Modifier.width(4.dp))

                    Text(
                        text = ("${data.offTime}s"),
                        color = CustomSilver,
                        fontSize = 15.sp,
                    )
                }
            }

            NavigationTriangle(modifier = Modifier.size(32.dp))
        }
    }
}

@Composable
fun NavigationTriangle(modifier: Modifier = Modifier)
{
    Icon(
        imageVector = Icons.Filled.ChevronRight,
        contentDescription = "Arrow",
        tint = CustomSilver,
        modifier = modifier
            .padding(start = 4.dp)
    )
}

class DeviceDashboardViewModel(): ViewModel()
{
    private var initialised = false
    val temp = EnvInfoElement<Float>("Temperature", Icons.Filled.Thermostat, Color(0xFFFF7070), "\u2103", )
    val hum = EnvInfoElement<Float>("Humidity", Icons.Filled.Cloud, Color(0xFF68ADFF), "%")
    val moist1 = EnvInfoElement<UShort>("Soil Moisture 1", Icons.Filled.WaterDrop, Color(0xFF003FFF), "%")
    val moist2 = EnvInfoElement<UShort>("Soil Moisture 2", Icons.Filled.WaterDrop, Color(0xFF003FFF), "%")

    private val _ventilation = MutableStateFlow(Ventilation(
        fanSpeed = 0.0f,
        onTime = 0,
        offTime = 0,
        onOffState = false
    ))
    val ventilation: StateFlow<Ventilation> = _ventilation.asStateFlow()

    fun onUpdateVentilation(fanSpeed: Float, onTime: Int, offTime: Int, onOffState: Boolean)
    {
        _ventilation.update { current ->
            current
                .withFanSpeedUpdated(fanSpeed)
                .withOnTimeUpdated(onTime)
                .withOffTimeUpdated(offTime)
                .withOnOffStateUpdated(onOffState)
        }
    }

    fun onUpdateFanSpeed(fanSpeed: Float)
    {
        _ventilation.update { current ->
            current.withFanSpeedUpdated(fanSpeed)
        }
    }


    fun requestDashboardInfo() = viewModelScope.launch()
    {
        XDevMessageBroker.outChannel.send(
            XDevMessageBroker.constructParameterlessRequest(
                OutCommands.OUTCMD_DEVICE_DASHBOARD_DATA_ENABLE.id))
        XDevMessageBroker.outChannel.send(
            XDevMessageBroker.constructParameterlessRequest(
                OutCommands.OUTCMD_REQUEST_ENV_THRESHOLDS.id))
    }

    fun initialise() = viewModelScope.launch()
    {
        if(!initialised)
        {
            initialised = true
            XDevMessageBroker.messages.collect { msg ->
                when(msg)
                {
                    is BrokerMessage.EnvMetricTemp -> temp.updateEnvMetrics(msg.current, msg.high, msg.low)
                    is BrokerMessage.EnvMetricHum -> hum.updateEnvMetrics(msg.current, msg.high, msg.low)
                    is BrokerMessage.EnvMetricSoilM1 -> moist1.updateEnvMetrics(msg.current, msg.high, msg.low)
                    is BrokerMessage.EnvMetricSoilM2 -> moist2.updateEnvMetrics(msg.current, msg.high, msg.low)
                    is BrokerMessage.EnvThresholdsTemp -> temp.updateThresholds(msg.maxThAct, msg.maxThImp, msg.minThAct, msg.minThImp)
                    is BrokerMessage.EnvThresholdsHum -> hum.updateThresholds(msg.maxThAct, msg.maxThImp, msg.minThAct, msg.minThImp)
                    is BrokerMessage.EnvThresholdsMoisture1 -> moist1.updateThresholds(msg.maxThAct, msg.maxThImp, msg.minThAct, msg.minThImp)
                    is BrokerMessage.EnvThresholdsMoisture2 -> moist2.updateThresholds(msg.maxThAct, msg.maxThImp, msg.minThAct, msg.minThImp)
                    else -> Unit
                }
            }
        }
    }
}
package com.example

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.compose.currentBackStackEntryAsState
import com.example.alarm.AlarmScheduler
import com.example.data.AppDatabase
import com.example.model.ScheduledAlarm
import com.example.model.ShiftConfig
import com.example.ui.theme.MyApplicationTheme
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.rememberMultiplePermissionsState
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MyApplicationTheme {
                TurnoSeguroApp()
            }
        }
    }
}

/**
 * Calcula o status atual do turno (trabalhando ou folga).
 *
 * DELEGA para AlarmScheduler.isWorkingAt() — FONTE DE VERDADE ÚNICA.
 * NÃO duplica lógica. Se a lógica mudar, muda num lugar só.
 */
fun calculateShiftStatus(config: ShiftConfig?): Boolean {
    if (config == null || !config.isShiftSyncEnabled) return false
    return AlarmScheduler.isWorkingAt(config, LocalDateTime.now())
}

@OptIn(ExperimentalPermissionsApi::class)
@Composable
fun TurnoSeguroApp() {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val context = LocalContext.current

    // Request permissions for high robustness
    val permissionsToRequest = mutableListOf<String>()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        permissionsToRequest.add(Manifest.permission.POST_NOTIFICATIONS)
    }
    
    val permissionState = rememberMultiplePermissionsState(permissions = permissionsToRequest)

    LaunchedEffect(Unit) {
        if (!permissionState.allPermissionsGranted && permissionsToRequest.isNotEmpty()) {
            permissionState.launchMultiplePermissionRequest()
        }
    }

    Scaffold(
        bottomBar = {
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                tonalElevation = 0.dp
            ) {
                NavigationBarItem(
                    selected = currentRoute == "home",
                    onClick = { navController.navigate("home") { launchSingleTop = true } },
                    icon = { Icon(Icons.Default.Home, contentDescription = "Início") },
                    label = { Text("Início", fontWeight = if (currentRoute == "home") FontWeight.Bold else FontWeight.Normal) }
                )
                NavigationBarItem(
                    selected = currentRoute == "history",
                    onClick = { navController.navigate("history") { launchSingleTop = true } },
                    icon = { Icon(Icons.Default.History, contentDescription = "Histórico") },
                    label = { Text("Histórico", fontWeight = if (currentRoute == "history") FontWeight.Bold else FontWeight.Normal) }
                )
                NavigationBarItem(
                    selected = currentRoute == "help",
                    onClick = { navController.navigate("help") { launchSingleTop = true } },
                    icon = { Icon(Icons.Default.HelpOutline, contentDescription = "Ajuda") },
                    label = { Text("Dúvidas", fontWeight = if (currentRoute == "help") FontWeight.Bold else FontWeight.Normal) }
                )
            }
        }
    ) { paddingValues ->
        NavHost(
            navController = navController,
            startDestination = "home",
            modifier = Modifier.padding(paddingValues)
        ) {
            composable("home") { HomeScreen() }
            composable("history") { HistoryScreen() }
            composable("help") { HelpScreen() }
        }
    }
}

@Composable
fun PermissionCheckCard() {
    val context = LocalContext.current
    var showBatteryOpt by remember { mutableStateOf(false) }
    var showExactAlarm by remember { mutableStateOf(false) }
    var showOverlay by remember { mutableStateOf(false) }

    // Re-check permissions every time the user returns from another screen
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
                showExactAlarm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    !alarmManager.canScheduleExactAlarms()
                } else false
                val powerManager = context.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
                showBatteryOpt = !powerManager.isIgnoringBatteryOptimizations(context.packageName)
                showOverlay = !Settings.canDrawOverlays(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (showExactAlarm || showOverlay || showBatteryOpt) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Atenção Crítica: O alarme pode falhar!",
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
                Spacer(modifier = Modifier.height(8.dp))
                
                if (showExactAlarm) {
                    Text("• O sistema bloqueou alarmes exatos.", color = MaterialTheme.colorScheme.onErrorContainer, fontSize = 14.sp)
                    Button(
                        onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                                    data = Uri.parse("package:${context.packageName}")
                                }
                                context.startActivity(intent)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp)
                    ) { Text("PERMITIR ALARMES EXATOS") }
                }

                if (showOverlay) {
                    Text("• O alarme não aparecerá na tela se o app estiver fechado.", color = MaterialTheme.colorScheme.onErrorContainer, fontSize = 14.sp)
                    Button(
                        onClick = {
                            val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply {
                                data = Uri.parse("package:${context.packageName}")
                            }
                            context.startActivity(intent)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp)
                    ) { Text("PERMITIR SOBREPOR TELA") }
                }

                if (showBatteryOpt) {
                    Text("• A bateria pode matar o alarme.", color = MaterialTheme.colorScheme.onErrorContainer, fontSize = 14.sp)
                    Button(
                        onClick = {
                            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                data = Uri.parse("package:${context.packageName}")
                            }
                            context.startActivity(intent)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp)
                    ) { Text("REMOVER LIMITE DE BATERIA") }
                }
            }
        }
    }
}

@Composable
fun HomeScreen() {
    val context = LocalContext.current
    val db = remember { AppDatabase.getDatabase(context).alarmDao() }
    val scope = rememberCoroutineScope()

    val shiftConfig by db.getShiftConfig().collectAsStateWithLifecycle(initialValue = null)
    val alarms by db.getAlarms().collectAsStateWithLifecycle(initialValue = emptyList())

    // Inicializa config padrão apenas se ainda não existe
    LaunchedEffect(Unit) {
        if (db.getShiftConfigSync() == null) {
            db.insertOrUpdateConfig(ShiftConfig(referenceStartEpochMillis = System.currentTimeMillis()))
        }
    }

    var showShiftDialog by remember { mutableStateOf(false) }

    // BUG A02 CORRIGIDO: LaunchedEffect(Unit) garante UM ÚNICO loop concorrente.
    // O loop lê shiftConfig da closure — Compose re-executa a lambda quando
    // shiftConfig muda via recomposição, mas não recria o loop.
    var isWorking by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            isWorking = calculateShiftStatus(shiftConfig)
            kotlinx.coroutines.delay(30_000)
        }
    }
    // Re-avalia imediatamente quando a config muda (sem esperar 30s)
    LaunchedEffect(shiftConfig) {
        isWorking = calculateShiftStatus(shiftConfig)
    }

    // Configuração do Ringtone
    val prefs = context.getSharedPreferences("TurnoSeguroPrefs", Context.MODE_PRIVATE)
    var ringtoneName by remember {
        mutableStateOf(
            prefs.getString("alarm_ringtone_uri", null)?.let {
                try {
                    android.media.RingtoneManager.getRingtone(context, android.net.Uri.parse(it))?.getTitle(context)
                } catch (e: Exception) { null }
            } ?: "Grito/Padrão (80s)"
        )
    }

    val ringtoneLauncher = rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            val uri: android.net.Uri? = result.data?.getParcelableExtra(
                android.media.RingtoneManager.EXTRA_RINGTONE_PICKED_URI
            )
            if (uri != null) {
                prefs.edit().putString("alarm_ringtone_uri", uri.toString()).apply()
                ringtoneName = android.media.RingtoneManager.getRingtone(context, uri)
                    ?.getTitle(context) ?: "Som Selecionado"
            } else {
                prefs.edit().remove("alarm_ringtone_uri").apply()
                ringtoneName = "Grito/Padrão (80s)"
            }
        }
    }

    if (showShiftDialog) {
        AjustarTurnoDialog(
            currentConfig = shiftConfig,
            onDismiss = { showShiftDialog = false },
            onSave = { newConfig ->
                scope.launch {
                    db.insertOrUpdateConfig(newConfig)
                    AlarmScheduler.scheduleAllEnabledAlarms(context)
                    showShiftDialog = false
                }
            }
        )
    }

    var editingAlarm by remember { mutableStateOf<ScheduledAlarm?>(null) }
    
    EditAlarmDialog(
        initialAlarm = editingAlarm,
        onDismiss = { editingAlarm = null },
        onConfirm = { updatedAlarm ->
            scope.launch {
                if (updatedAlarm.id == 0) {
                    db.insertAlarm(updatedAlarm)
                } else {
                    db.updateAlarm(updatedAlarm)
                }
                AlarmScheduler.scheduleAllEnabledAlarms(context)
                editingAlarm = null
            }
        },
        onDelete = { alarmToDelete ->
            scope.launch {
                if (alarmToDelete.id != 0) {
                    db.deleteAlarm(alarmToDelete)
                    AlarmScheduler.cancelAlarm(context, alarmToDelete.id)
                }
                editingAlarm = null
            }
        }
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(horizontal = 16.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Spacer(modifier = Modifier.height(16.dp))
        
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Turno Seguro",
                fontSize = 26.sp,
                fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.primary
            )
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "P",
                    fontSize = 20.sp,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        Text(
            text = "Praticidade e Segurança para o seu plantão.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 14.sp
        )
        
        Spacer(modifier = Modifier.height(16.dp))
        PermissionCheckCard()
        Spacer(modifier = Modifier.height(8.dp))

        // Status Card
        Card(
            colors = CardDefaults.cardColors(
                containerColor = if (isWorking) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer
            ),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(24.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column {
                        Box(
                            modifier = Modifier
                                .background(Color.Black.copy(alpha = 0.5f), CircleShape)
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "STATUS AGORA",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.sp
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = if (isWorking) "Trabalhando" else "Na Folga",
                            fontSize = 36.sp,
                            fontWeight = FontWeight.Black,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    Box(
                        modifier = Modifier
                            .background(MaterialTheme.colorScheme.surface, CircleShape)
                            .padding(16.dp)
                    ) {
                        Icon(
                            imageVector = if (isWorking) Icons.Default.Work else Icons.Default.Bedtime,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }
                
                Spacer(modifier = Modifier.height(20.dp))
                
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.1f), RoundedCornerShape(12.dp))
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (isWorking) Icons.Default.CheckCircle else Icons.Default.PauseCircleFilled,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = if (isWorking) "Seus alarmes tocarão normalmente." else "Seus alarmes estão silenciados até o próximo plantão.",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }
        
        Spacer(modifier = Modifier.height(24.dp))

        // Alarms Settings
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), 
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "A Escala é 12x36",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Ajuste quando iniciou o plantão",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = { showShiftDialog = true },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Text("ARRUMAR", fontWeight = FontWeight.Bold)
                    }
                }
                
                Spacer(modifier = Modifier.height(12.dp))
                
                // Botão de Selecionar Toque
                OutlinedButton(
                    onClick = {
                        val intent = Intent(android.media.RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                            putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_TYPE, android.media.RingtoneManager.TYPE_ALARM)
                            putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                            putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                            val currentUriStr = prefs.getString("alarm_ringtone_uri", null)
                            if (currentUriStr != null) {
                                putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, android.net.Uri.parse(currentUriStr))
                            } else {
                                putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_ALARM))
                            }
                        }
                        ringtoneLauncher.launch(intent)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(imageVector = Icons.Default.AddCircle, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = "Ringtone: $ringtoneName", maxLines = 1)
                }
                
                Divider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(vertical = 16.dp))
                
                val activeAlarms = alarms.filter { it.isEnabled }
                val inactiveAlarms = alarms.filter { !it.isEnabled }

                if (activeAlarms.isEmpty() && inactiveAlarms.isEmpty()) {
                    Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        Text("Você não possui alarmes. Clique no botão abaixo para adicionar.", color = MaterialTheme.colorScheme.outline, fontSize = 14.sp, textAlign = TextAlign.Center)
                    }
                } else {
                    AlarmGroupView(
                        title = "ALARMES LIGADOS",
                        alarms = activeAlarms,
                        onToggle = { alarm ->
                            scope.launch {
                                db.updateAlarm(alarm.copy(isEnabled = !alarm.isEnabled))
                                AlarmScheduler.scheduleAllEnabledAlarms(context)
                            }
                        },
                        onEdit = { editingAlarm = it }
                    )
                    
                    Spacer(modifier = Modifier.height(16.dp))

                    AlarmGroupView(
                        title = "ALARMES DESLIGADOS",
                        alarms = inactiveAlarms,
                        onToggle = { alarm ->
                            scope.launch {
                                db.updateAlarm(alarm.copy(isEnabled = !alarm.isEnabled))
                                AlarmScheduler.scheduleAllEnabledAlarms(context)
                            }
                        },
                        onEdit = { editingAlarm = it }
                    )
                }
            }
        }
        
        Spacer(modifier = Modifier.height(24.dp))
        
        Button(
            onClick = { editingAlarm = ScheduledAlarm(hour = 7, minute = 0, label = "") },
            modifier = Modifier.fillMaxWidth().height(64.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary),
            shape = RoundedCornerShape(16.dp)
        ) {
            Icon(Icons.Default.AddAlarm, contentDescription = null, modifier = Modifier.size(24.dp))
            Spacer(modifier = Modifier.width(12.dp))
            Text("NOVO ALARME", fontSize = 18.sp, fontWeight = FontWeight.Black)
        }
        
        Spacer(modifier = Modifier.height(32.dp))
    }
}

@Composable
fun AjustarTurnoDialog(
    currentConfig: ShiftConfig?,
    onDismiss: () -> Unit,
    onSave: (ShiftConfig) -> Unit
) {
    var selectedDay by remember { mutableStateOf("Hoje") }
    var hourText by remember { mutableStateOf("19") }
    var minuteText by remember { mutableStateOf("00") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                "Ajustar Escala",
                fontWeight = FontWeight.Black,
                fontSize = 22.sp
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    "Para o aplicativo não te acordar na folga, ele precisa saber exatamente quando começou ou começará o seu último/próximo plantão:",
                    fontSize = 14.sp
                )
                Spacer(modifier = Modifier.height(16.dp))
                
                Text("O plantão começou ou começará em qual dia?", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Spacer(modifier = Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    FilterChip(
                        selected = selectedDay == "Ontem",
                        onClick = { selectedDay = "Ontem" },
                        label = { Text("Ontem") }
                    )
                    FilterChip(
                        selected = selectedDay == "Hoje",
                        onClick = { selectedDay = "Hoje" },
                        label = { Text("Hoje") }
                    )
                    FilterChip(
                        selected = selectedDay == "Amanhã",
                        onClick = { selectedDay = "Amanhã" },
                        label = { Text("Amanhã") }
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))
                Text("E em qual horário exato (00 até 23)?", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Spacer(modifier = Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = hourText,
                        onValueChange = { if (it.length <= 2) hourText = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        label = { Text("Hora") }
                    )
                    Text(" : ", fontWeight = FontWeight.Black, fontSize = 24.sp, modifier = Modifier.padding(horizontal = 8.dp))
                    OutlinedTextField(
                        value = minuteText,
                        onValueChange = { if (it.length <= 2) minuteText = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        label = { Text("Min") }
                    )
                }
            }
        },
        confirmButton = {
            // BUG M02 CORRIGIDO: validação explícita antes de salvar.
            // Antes: toIntOrNull() ?: 19 silenciosamente ignorava erro.
            // Agora: valida range e exibe erro ao usuário.
            var inputError by remember { mutableStateOf("") }

            Column {
                if (inputError.isNotEmpty()) {
                    Text(
                        text = inputError,
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 13.sp,
                        modifier = androidx.compose.ui.Modifier.padding(bottom = 8.dp)
                    )
                }
                Button(
                    onClick = {
                        val h = hourText.toIntOrNull()
                        val m = minuteText.toIntOrNull()

                        when {
                            h == null || h !in 0..23 -> inputError = "Hora inválida. Use 0 a 23."
                            m == null || m !in 0..59 -> inputError = "Minuto inválido. Use 0 a 59."
                            else -> {
                                inputError = ""
                                val today = LocalDate.now()
                                val targetDate = when (selectedDay) {
                                    "Ontem" -> today.minusDays(1)
                                    "Amanhã" -> today.plusDays(1)
                                    else    -> today
                                }
                                val targetDateTime = targetDate.atTime(h, m, 0)
                                val epochMillis = targetDateTime
                                    .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                                val newConfig = currentConfig?.copy(
                                    referenceStartEpochMillis = epochMillis
                                ) ?: ShiftConfig(referenceStartEpochMillis = epochMillis)
                                onSave(newConfig)
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary
                    )
                ) {
                    Text("CONFIRMAR MINHA ESCALA", fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("CANCELAR", color = MaterialTheme.colorScheme.outline)
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditAlarmDialog(
    initialAlarm: ScheduledAlarm?,
    onDismiss: () -> Unit,
    onConfirm: (ScheduledAlarm) -> Unit,
    onDelete: (ScheduledAlarm) -> Unit
) {
    if (initialAlarm == null) return
    var hour by remember { mutableIntStateOf(initialAlarm.hour) }
    var minute by remember { mutableIntStateOf(initialAlarm.minute) }
    var label by remember { mutableStateOf(initialAlarm.label) }
    val timePickerState = rememberTimePickerState(initialHour = hour, initialMinute = minute, is24Hour = true)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (initialAlarm.id == 0) "Criar Novo Alarme" else "Editar Alarme",
                fontWeight = FontWeight.Black,
                fontSize = 22.sp
            )
        },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                TimePicker(state = timePickerState)
                Spacer(modifier = Modifier.height(16.dp))
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Nome (Ex: Fazer Ronda)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (initialAlarm.id != 0) {
                    Spacer(modifier = Modifier.height(24.dp))
                    TextButton(
                        onClick = { onDelete(initialAlarm) },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("APAGAR ESTE ALARME", fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                onConfirm(initialAlarm.copy(hour = timePickerState.hour, minute = timePickerState.minute, label = label))
            }) {
                Text("SALVAR", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("CANCELAR") }
        }
    )
}

@Composable
fun HistoryScreen() {
    val context = LocalContext.current
    val db = remember { AppDatabase.getDatabase(context).alarmDao() }
    val history by db.getHistory().collectAsStateWithLifecycle(initialValue = emptyList())

    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(16.dp)) {
        Spacer(modifier = Modifier.height(16.dp))
        Text("O que aconteceu", fontSize = 28.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onBackground)
        Text("Histórico dos últimos alarmes do plantão.", fontSize = 14.sp, color = MaterialTheme.colorScheme.outline)
        Spacer(modifier = Modifier.height(24.dp))
        
        if (history.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Nenhum alarme tocou ainda.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(history) { entry ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(entry.description, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(modifier = Modifier.height(8.dp))
                            val dateStr = Instant.ofEpochMilli(entry.epochMillis).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd/MM/yyyy • HH:mm"))
                            Text(dateStr, fontSize = 12.sp, color = MaterialTheme.colorScheme.outline, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun HelpScreen() {
    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(16.dp).verticalScroll(rememberScrollState())) {
        Spacer(modifier = Modifier.height(16.dp))
        Text("Tirando Dúvidas", fontSize = 28.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onBackground)
        Text("Manual para uso fácil.", fontSize = 14.sp, color = MaterialTheme.colorScheme.outline)
        Spacer(modifier = Modifier.height(24.dp))
        
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("O que este aplicativo faz?", fontSize = 18.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary)
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text("Este aplicativo poupa o seu tempo e evita sustos. Você configura os alarmes apenas uma vez. O aplicativo entende a sua escala 12x36 e toca os alarmes apenas no dia que você está no plantão. Na sua folga, ele deixa você dormir em paz, tudo automaticamente.", fontSize = 15.sp, lineHeight = 22.sp)
                
                Divider(modifier = Modifier.padding(vertical = 24.dp), color = MaterialTheme.colorScheme.outlineVariant)
                
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Deu erro e está na Folga?", fontSize = 18.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.error)
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text("Se o aplicativo disser que é sua folga, mas você está trabalhando hoje (ou trocou de turno), basta ir na tela inicial, clicar no botão azul 'ARRUMAR' e dizer a ele quando começou ou vai começar o seu plantão de hoje.", fontSize = 15.sp, lineHeight = 22.sp)

                Divider(modifier = Modifier.padding(vertical = 24.dp), color = MaterialTheme.colorScheme.outlineVariant)
                
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.VolumeUp, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Qual toque ele faz?", fontSize = 18.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary)
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text("Ele utiliza o som de alarme padrão do seu celular configurado nas opções e tocará no volume máximo que o celular permitir, sobrepondo o bloqueio de tela para você deslizar e desligar sem dificuldades.", fontSize = 15.sp, lineHeight = 22.sp)
            }
        }
        Spacer(modifier = Modifier.height(32.dp))
    }
}

@Composable
fun AlarmGroupView(title: String, alarms: List<ScheduledAlarm>, onToggle: (ScheduledAlarm) -> Unit, onEdit: (ScheduledAlarm) -> Unit) {
    if (alarms.isEmpty()) return
    Column(modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp)).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)).padding(16.dp)) {
        Text(text = title, fontSize = 13.sp, color = MaterialTheme.colorScheme.outline, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
        Spacer(modifier = Modifier.height(8.dp))
        alarms.forEachIndexed { index, alarm ->
            Row(
                modifier = Modifier.fillMaxWidth().clickable { onEdit(alarm) }.padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(text = String.format("%02d:%02d", alarm.hour, alarm.minute), fontSize = 32.sp, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Black)
                    if (alarm.label.isNotEmpty()) {
                        Text(text = alarm.label, fontSize = 13.sp, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
                    }
                }
                
                Switch(
                    checked = alarm.isEnabled,
                    onCheckedChange = { onToggle(alarm) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.primary,
                        checkedTrackColor = MaterialTheme.colorScheme.secondaryContainer
                    )
                )
            }
            if (index < alarms.size - 1) {
                Divider(color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.padding(vertical = 6.dp))
            }
        }
    }
}

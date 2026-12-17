package ar.edu.dai.robotmonitor.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ar.edu.dai.robotmonitor.domain.RobotFilter
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val timeFormat = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault())
private val CriticalColor = Color(0xFFB3261E)

/** UI sin estado propio de negocio: dibuja [state] y comunica acciones. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RobotScreen(
    state: RobotUiState,
    search: String,
    onRefresh: () -> Unit,
    onFilterChange: (RobotFilter) -> Unit,
    onSearchChange: (String) -> Unit,
    onRequestOperation: (String) -> Unit,
    onQueryOperator: () -> Unit
) {
    Scaffold { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text("Robot Operations Monitor", style = MaterialTheme.typography.headlineSmall)
                Text("DAI · MVVM + Repository + Room", style = MaterialTheme.typography.labelMedium)
            }
            item { OperatorCard(state.operator, onQueryOperator) }
            item {
                OutlinedTextField(value = search, onValueChange = onSearchChange,
                    label = { Text("Buscar por nombre o ID") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = state.filter == RobotFilter.ALL,
                        onClick = { onFilterChange(RobotFilter.ALL) }, label = { Text("Todos") })
                    FilterChip(selected = state.filter == RobotFilter.CRITICAL,
                        onClick = { onFilterChange(RobotFilter.CRITICAL) },
                        label = { Text("Críticos (ERROR o batería < 20%)") })
                }
            }
            item {
                Button(onClick = onRefresh, enabled = !state.isRefreshing,
                    modifier = Modifier.fillMaxWidth()) { Text("Actualizar") }
                if (state.isRefreshing) LinearProgressIndicator(Modifier.fillMaxWidth())
                FleetStatusText(state)
            }
            if (state.fleet is FleetStatus.Data) {
                item { Text("Robots: ${state.visible.size} de ${state.totalCount}",
                    style = MaterialTheme.typography.titleMedium) }
                if (state.visible.isEmpty()) {
                    item { Text("Ningún robot coincide con el filtro o la búsqueda.") }
                }
            }
            items(state.visible, key = { it.robot.id }) { item ->
                RobotCard(item, onOperation = { onRequestOperation(item.robot.id) })
            }
        }
    }
}

@Composable
private fun OperatorCard(operator: OperatorUiState, onQuery: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("Operador", style = MaterialTheme.typography.titleSmall)
            OutlinedButton(onClick = onQuery, enabled = !operator.loading) { Text("Consultar operador") }
            if (operator.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(operator.message, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun FleetStatusText(state: RobotUiState) {
    val sync = state.lastSyncAt?.let { "Última consulta exitosa: ${timeFormat.format(Instant.ofEpochMilli(it))}" }
    when (val fleet = state.fleet) {
        FleetStatus.InitialLoading -> Text("Cargando flota por primera vez…")
        is FleetStatus.ErrorNoData -> Text("Error sin datos almacenados: ${fleet.message}",
            color = CriticalColor)
        is FleetStatus.Empty -> {
            Text("Flota vacía confirmada por el servidor.", fontWeight = FontWeight.SemiBold)
            fleet.error?.let {
                Text("Error en la última consulta: $it. Se conserva la última información válida.",
                    color = CriticalColor)
            }
        }
        is FleetStatus.Data -> fleet.error?.let {
            Text("Error en la última consulta: $it. Se muestran datos almacenados.", color = CriticalColor)
        }
    }
    sync?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
}

@Composable
private fun RobotCard(item: RobotItemUi, onOperation: () -> Unit) {
    val robot = item.robot
    val colors = if (item.critical) {
        CardDefaults.cardColors(containerColor = Color(0xFFFCE8E6))
    } else CardDefaults.cardColors()
    Card(Modifier.fillMaxWidth(), colors = colors) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("${robot.id} · ${robot.name}", style = MaterialTheme.typography.titleMedium)
            if (item.critical) Text("CRÍTICO", color = CriticalColor, fontWeight = FontWeight.Bold)
            Text("Sector: ${robot.sector}")
            Text("Batería: ${robot.battery}% · Estado: ${robot.status}")
            LinearProgressIndicator(progress = { (robot.battery / 100f).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth())
            Text("Antigüedad de telemetría: ${item.ageSeconds}s", style = MaterialTheme.typography.bodySmall)
            Button(onClick = onOperation, enabled = item.canRequest, modifier = Modifier.fillMaxWidth()) {
                Text("Solicitar operación")
            }
            if (!item.canRequest) {
                Text("No se puede solicitar: " + item.blockReasons.joinToString("; "),
                    style = MaterialTheme.typography.bodySmall)
            }
            item.lastBlockedAttempt?.let {
                Text("Última acción bloqueada: " + it.joinToString("; "),
                    style = MaterialTheme.typography.bodySmall, color = CriticalColor)
            }
            OperationText(item.operation)
        }
    }
}

@Composable
private fun OperationText(op: OperationState?) {
    val (text, color) = when (op) {
        null -> return
        OperationState.InProgress -> "Solicitud en curso…" to Color.Unspecified
        is OperationState.Accepted ->
            "Solicitud aceptada (no confirma ejecución física). ${op.detail}" to Color(0xFF1B6E3A)
        is OperationState.Rejected -> "Solicitud rechazada explícitamente. ${op.detail}" to CriticalColor
        is OperationState.Unknown ->
            "Resultado desconocido: ${op.reason}. No se reenvía automáticamente." to Color(0xFF8A5A00)
    }
    Text("Resultado: $text", color = color, style = MaterialTheme.typography.bodyMedium)
}

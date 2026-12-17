package ar.edu.dai.robotmonitor.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import ar.edu.dai.robotmonitor.RobotMonitorApp
import ar.edu.dai.robotmonitor.data.OperationResult
import ar.edu.dai.robotmonitor.data.OperatorRepository
import ar.edu.dai.robotmonitor.data.RefreshResult
import ar.edu.dai.robotmonitor.data.RobotRepository
import ar.edu.dai.robotmonitor.domain.FleetSnapshot
import ar.edu.dai.robotmonitor.domain.OperationRules
import ar.edu.dai.robotmonitor.domain.RobotFilter
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class RobotViewModel(
    private val repository: RobotRepository,
    private val operatorRepository: OperatorRepository,
    private val savedState: SavedStateHandle,
    private val clock: () -> Long = System::currentTimeMillis
) : ViewModel() {

    private data class RefreshState(val isRefreshing: Boolean = false, val error: String? = null)

    // Filtro y búsqueda sobreviven a rotación (ViewModel) y a muerte del proceso (SavedStateHandle).
    private val filter: StateFlow<RobotFilter> = savedState.getStateFlow(KEY_FILTER, RobotFilter.ALL)
    val search: StateFlow<String> = savedState.getStateFlow(KEY_SEARCH, "")

    private val refreshState = MutableStateFlow(RefreshState())
    private val operations = MutableStateFlow<Map<String, OperationState>>(emptyMap())
    private val blockedAttempts = MutableStateFlow<Map<String, List<String>>>(emptyMap())
    private val operator = MutableStateFlow(OperatorUiState())
    private var refreshJob: Job? = null

    /** Última flota observada en Room; null hasta la primera lectura local. */
    private val fleet: StateFlow<FleetSnapshot?> =
        repository.fleet.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Reloj para recalcular antigüedad y habilitación mientras la UI observa. */
    private val ticker = flow {
        while (true) {
            emit(clock())
            delay(1_000)
        }
    }

    private data class Inputs(
        val fleet: FleetSnapshot?,
        val refresh: RefreshState,
        val operations: Map<String, OperationState>,
        val blocked: Map<String, List<String>>
    )

    val uiState: StateFlow<RobotUiState> = combine(
        combine(fleet, refreshState, operations, blockedAttempts, ::Inputs),
        filter, search, operator, ticker
    ) { inputs, filter, search, operator, now ->
        buildState(inputs, filter, search, operator, now)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RobotUiState())

    init {
        // Carga inicial controlada: una vez por ViewModel, no por recomposición ni rotación.
        refresh()
    }

    fun refresh() {
        if (refreshJob?.isActive == true) return
        refreshState.update { it.copy(isRefreshing = true) }
        refreshJob = viewModelScope.launch {
            refreshState.value = when (val result = repository.refresh()) {
                RefreshResult.Success -> {
                    // Los motivos de un intento bloqueado se calcularon con la flota anterior:
                    // con datos nuevos ya no aplican y mostrarlos confundiría.
                    blockedAttempts.value = emptyMap()
                    RefreshState(isRefreshing = false, error = null)
                }
                is RefreshResult.Failure -> RefreshState(isRefreshing = false, error = result.message)
            }
        }
    }

    fun setFilter(value: RobotFilter) { savedState[KEY_FILTER] = value }

    fun setSearch(value: String) { savedState[KEY_SEARCH] = value }

    /**
     * Valida de nuevo con los datos locales actuales, independientemente del botón.
     * Se ejecuta en el hilo principal: la verificación y la marca "en curso" son atómicas
     * respecto de otros toques, lo que impide solicitudes duplicadas.
     */
    fun requestOperation(robotId: String) {
        val now = clock()
        val robot = fleet.value?.robots?.firstOrNull { it.id == robotId }
        val inProgress = operations.value[robotId] == OperationState.InProgress
        val reasons = if (robot == null) listOf("Robot sin datos locales")
        else OperationRules.motivosDeBloqueo(robot, now, inProgress)
        if (reasons.isNotEmpty()) {
            blockedAttempts.update { it + (robotId to reasons) }
            return
        }
        blockedAttempts.update { it - robotId }
        operations.update { it + (robotId to OperationState.InProgress) }
        // Se envía una sola vez. No hay reintento automático ante rotación, reinicio o reconexión.
        viewModelScope.launch {
            val state = when (val result = repository.requestOperation(robotId)) {
                is OperationResult.Accepted -> OperationState.Accepted(result.detail)
                is OperationResult.Rejected -> OperationState.Rejected(result.detail)
                is OperationResult.Unknown -> OperationState.Unknown(result.reason)
            }
            operations.update { it + (robotId to state) }
        }
    }

    fun queryOperator() {
        if (operator.value.loading) return
        operator.value = OperatorUiState(loading = true, message = "Consultando operador...")
        viewModelScope.launch {
            operator.value = OperatorUiState(loading = false, message = operatorRepository.consultar())
        }
    }

    private fun buildState(
        inputs: Inputs,
        filter: RobotFilter,
        search: String,
        operator: OperatorUiState,
        now: Long
    ): RobotUiState {
        val snapshot = inputs.fleet
        val error = inputs.refresh.error
        val status = when {
            snapshot == null -> FleetStatus.InitialLoading
            snapshot.robots.isNotEmpty() -> FleetStatus.Data(error)
            snapshot.lastSyncAt != null -> FleetStatus.Empty(error)
            error != null -> FleetStatus.ErrorNoData(error)
            else -> FleetStatus.InitialLoading
        }
        val query = search.trim()
        val visible = snapshot?.robots.orEmpty()
            .filter { filter == RobotFilter.ALL || it.isCritical }
            .filter { query.isEmpty() || it.name.contains(query, true) || it.id.contains(query, true) }
            .map { robot ->
                val op = inputs.operations[robot.id]
                RobotItemUi(
                    robot = robot,
                    ageSeconds = robot.ageSecondsCeil(now),
                    critical = robot.isCritical,
                    blockReasons = OperationRules.motivosDeBloqueo(
                        robot, now, op == OperationState.InProgress
                    ),
                    operation = op,
                    lastBlockedAttempt = inputs.blocked[robot.id]
                )
            }
        return RobotUiState(
            fleet = status,
            isRefreshing = inputs.refresh.isRefreshing,
            lastSyncAt = snapshot?.lastSyncAt,
            totalCount = snapshot?.robots?.size ?: 0,
            visible = visible,
            filter = filter,
            operator = operator
        )
    }

    companion object {
        private const val KEY_FILTER = "filter"
        private const val KEY_SEARCH = "search"

        val Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as RobotMonitorApp
                RobotViewModel(
                    app.container.robotRepository,
                    app.container.operatorRepository,
                    createSavedStateHandle()
                )
            }
        }
    }
}

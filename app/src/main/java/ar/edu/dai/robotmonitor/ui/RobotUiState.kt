package ar.edu.dai.robotmonitor.ui

import ar.edu.dai.robotmonitor.domain.Robot
import ar.edu.dai.robotmonitor.domain.RobotFilter

/** Situación de la flota que la UI debe distinguir. */
sealed interface FleetStatus {
    /** Todavía no hay datos locales ni una consulta confirmada. */
    data object InitialLoading : FleetStatus
    /** La última consulta falló y no hay información almacenada. */
    data class ErrorNoData(val message: String) : FleetStatus
    /** Una consulta exitosa confirmó una flota vacía. [error]: falla posterior, si la hubo. */
    data class Empty(val error: String?) : FleetStatus
    /** Hay robots almacenados. [error]: la última consulta falló y se muestran datos guardados. */
    data class Data(val error: String?) : FleetStatus
}

/** Resultado de la última solicitud operativa de un robot. */
sealed interface OperationState {
    data object InProgress : OperationState
    /** Aceptada por el gateway: no demuestra ejecución física. */
    data class Accepted(val detail: String) : OperationState
    data class Rejected(val detail: String) : OperationState
    data class Unknown(val reason: String) : OperationState
}

data class RobotItemUi(
    val robot: Robot,
    val ageSeconds: Long,
    val critical: Boolean,
    /** Vacía si se permite iniciar una solicitud ahora. */
    val blockReasons: List<String>,
    val operation: OperationState?,
    /** Motivos por los que el ViewModel rechazó la última acción, si ocurrió. */
    val lastBlockedAttempt: List<String>?
) {
    val canRequest: Boolean get() = blockReasons.isEmpty()
}

data class OperatorUiState(val loading: Boolean = false, val message: String = "Sin consulta")

data class RobotUiState(
    val fleet: FleetStatus = FleetStatus.InitialLoading,
    val isRefreshing: Boolean = false,
    val lastSyncAt: Long? = null,
    val totalCount: Int = 0,
    val visible: List<RobotItemUi> = emptyList(),
    val filter: RobotFilter = RobotFilter.ALL,
    val operator: OperatorUiState = OperatorUiState()
)

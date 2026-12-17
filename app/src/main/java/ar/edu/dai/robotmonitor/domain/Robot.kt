package ar.edu.dai.robotmonitor.domain

/** Modelo de dominio: independiente de Retrofit y de Room. */
data class Robot(
    val id: String,
    val name: String,
    val sector: String,
    val battery: Int,
    val status: String,
    val updatedAt: Long
) {
    /** Crítico: estado ERROR o batería estrictamente inferior al 20%. */
    val isCritical: Boolean get() = status == STATUS_ERROR || battery < BATTERY_MIN

    fun ageMillis(now: Long): Long = now - updatedAt

    /** Segundos redondeados hacia arriba: 30,4 s se muestra como 31 s, coherente con el límite "no mayor a 30 s". */
    fun ageSecondsCeil(now: Long): Long = Math.floorDiv(ageMillis(now) + 999, 1000L)

    companion object {
        const val STATUS_IDLE = "IDLE"
        const val STATUS_ERROR = "ERROR"
        const val BATTERY_MIN = 20
        const val MAX_TELEMETRY_AGE_MS = 30_000L
    }
}

enum class RobotFilter { ALL, CRITICAL }

/** Última representación completa conocida de la flota, según la fuente local. */
data class FleetSnapshot(
    val robots: List<Robot>,
    /** Instante de la última consulta exitosa; null si nunca se confirmó la flota. */
    val lastSyncAt: Long?
)

/**
 * Reglas para iniciar una nueva solicitud operativa. Se aplican al habilitar el botón
 * y nuevamente al procesar la acción en el ViewModel.
 */
object OperationRules {
    fun motivosDeBloqueo(robot: Robot, now: Long, solicitudEnCurso: Boolean): List<String> {
        val motivos = mutableListOf<String>()
        if (robot.status != Robot.STATUS_IDLE) motivos += "Estado ${robot.status} (se requiere IDLE)"
        if (robot.battery < Robot.BATTERY_MIN) {
            motivos += "Batería ${robot.battery}% (mínimo ${Robot.BATTERY_MIN}%)"
        }
        val age = robot.ageMillis(now)
        if (age < 0) {
            motivos += "Telemetría con marca de tiempo futura"
        } else if (age > Robot.MAX_TELEMETRY_AGE_MS) {
            motivos += "Telemetría de ${robot.ageSecondsCeil(now)}s (máximo ${Robot.MAX_TELEMETRY_AGE_MS / 1000}s)"
        }
        if (solicitudEnCurso) motivos += "Ya hay una solicitud en curso"
        return motivos
    }
}

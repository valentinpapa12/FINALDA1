package ar.edu.dai.robotmonitor.data

import ar.edu.dai.robotmonitor.domain.FleetSnapshot
import ar.edu.dai.robotmonitor.domain.Robot
import ar.edu.dai.robotmonitor.local.RobotDao
import ar.edu.dai.robotmonitor.local.RobotEntity
import ar.edu.dai.robotmonitor.remote.RobotApi
import ar.edu.dai.robotmonitor.remote.RobotDto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import retrofit2.HttpException
import java.io.IOException
import java.net.SocketTimeoutException

sealed interface RefreshResult {
    data object Success : RefreshResult
    data class Failure(val message: String) : RefreshResult
}

sealed interface OperationResult {
    data class Accepted(val detail: String) : OperationResult
    data class Rejected(val detail: String) : OperationResult
    /** No se recibió respuesta interpretable: la solicitud pudo o no haber llegado. */
    data class Unknown(val reason: String) : OperationResult
}

/**
 * Room es la fuente de verdad observable. La red solo alimenta a Room:
 * una consulta exitosa reemplaza la flota de forma atómica; un error no toca los datos guardados.
 */
class RobotRepository(
    private val api: RobotApi,
    private val dao: RobotDao,
    private val clock: () -> Long = System::currentTimeMillis
) {
    val fleet: Flow<FleetSnapshot> = combine(dao.observarTodos(), dao.observarSync()) { rows, sync ->
        FleetSnapshot(rows.map { it.toDomain() }, sync?.lastSuccessAt)
    }

    suspend fun refresh(): RefreshResult = try {
        val dtos = api.obtenerRobots()
        val entities = dtos.map { it.toEntity() }
        if (entities.map { it.id }.distinct().size != entities.size) {
            throw InvalidDataException("IDs duplicados en la respuesta")
        }
        dao.reemplazarFlota(entities, clock())
        RefreshResult.Success
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        RefreshResult.Failure(describeFetchError(e))
    }

    suspend fun requestOperation(robotId: String): OperationResult = try {
        val reply = api.solicitarOperacion(robotId)
        @Suppress("USELESS_CAST")
        val detail = (reply.detail as String?).orEmpty()
        if (reply.accepted) OperationResult.Accepted(detail) else OperationResult.Rejected(detail)
    } catch (e: CancellationException) {
        throw e
    } catch (e: SocketTimeoutException) {
        OperationResult.Unknown("Sin respuesta (timeout)")
    } catch (e: HttpException) {
        OperationResult.Unknown("HTTP ${e.code()} sin confirmación")
    } catch (e: IOException) {
        OperationResult.Unknown("Falla de comunicación")
    } catch (e: Exception) {
        OperationResult.Unknown("Respuesta no interpretable")
    }

    private fun describeFetchError(e: Exception): String = when (e) {
        is HttpException -> "Error HTTP ${e.code()}"
        is SocketTimeoutException -> "Tiempo de espera agotado"
        is InvalidDataException -> "Respuesta inválida: ${e.message}"
        is IOException -> e.message?.takeIf { it.contains("mock_config") } ?: "Error de comunicación"
        else -> "Respuesta inválida"
    }
}

private class InvalidDataException(message: String) : Exception(message)

/** Gson puede dejar campos nulos aunque el tipo Kotlin no lo permita: validar antes de persistir. */
@Suppress("USELESS_CAST", "SENSELESS_COMPARISON")
private fun RobotDto.toEntity(): RobotEntity {
    val id = (id as String?)?.takeIf { it.isNotBlank() } ?: throw InvalidDataException("robot sin ID")
    val name = (name as String?) ?: throw InvalidDataException("$id sin nombre")
    val sector = (sector as String?) ?: throw InvalidDataException("$id sin sector")
    val status = (status as String?) ?: throw InvalidDataException("$id sin estado")
    if (battery !in 0..100) throw InvalidDataException("batería fuera de rango en $id")
    if (updatedAt <= 0L) throw InvalidDataException("$id sin updatedAt")
    return RobotEntity(id, name, sector, battery, status, updatedAt)
}

private fun RobotEntity.toDomain() = Robot(id, name, sector, battery, status, updatedAt)

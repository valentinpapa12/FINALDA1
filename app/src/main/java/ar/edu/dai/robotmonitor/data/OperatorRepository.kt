package ar.edu.dai.robotmonitor.data

import ar.edu.dai.robotmonitor.mock.OperatorSource
import ar.edu.dai.robotmonitor.remote.ApiClient
import kotlinx.coroutines.CancellationException

/** Consulta auxiliar del directorio ficticio de operadores. No autentica ni autoriza. */
class OperatorRepository(private val client: ApiClient) {
    suspend fun consultar(): String = try {
        val publico = client.operatorSource() == OperatorSource.PUBLIC
        val origen = if (publico) "HTTPS público" else "Mock local"
        val api = if (publico) client.publicOperator else client.mockOperator
        val ficha = api.consultarOperador()
        "$origen: ${ficha.name} (${ficha.username})"
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        "No se pudo consultar el operador."
    }
}

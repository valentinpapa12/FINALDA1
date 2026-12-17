package ar.edu.dai.robotmonitor

import android.app.Application
import ar.edu.dai.robotmonitor.data.OperatorRepository
import ar.edu.dai.robotmonitor.data.RobotRepository
import ar.edu.dai.robotmonitor.local.RobotDatabase
import ar.edu.dai.robotmonitor.mock.MockSettings
import ar.edu.dai.robotmonitor.remote.ApiClient

/** Contenedor manual de dependencias: una sola instancia de clientes y base por proceso. */
class RobotMonitorApp : Application() {
    val container: AppContainer by lazy { AppContainer(this) }
}

class AppContainer(app: Application) {
    private val client = ApiClient(MockSettings(app))
    private val database = RobotDatabase.get(app)
    val robotRepository = RobotRepository(client.api, database.robotDao())
    val operatorRepository = OperatorRepository(client)
}

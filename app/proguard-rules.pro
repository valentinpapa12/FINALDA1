# Gson utiliza reflexión para estos DTO de contrato HTTP.
-keep class ar.edu.dai.robotmonitor.remote.RobotDto { *; }
-keep class ar.edu.dai.robotmonitor.remote.OperationReply { *; }
-keep class ar.edu.dai.robotmonitor.remote.OperatorDto { *; }

# Lifecycle 2.8.3 + Compose UI 1.6.x (BOM 2024.06.00): collectAsStateWithLifecycle() busca por reflexión
# androidx.compose.ui.platform.LocalLifecycleOwner. La regla condicional (-if) que trae la librería no
# se activa porque R8 integra la clase y elimina el getter: el build Release falla al abrir con
# "CompositionLocal LocalLifecycleOwner not present" (en Debug no se manifiesta). Se conserva siempre.
-keep public class androidx.compose.ui.platform.AndroidCompositionLocals_androidKt {
    public static *** getLocalLifecycleOwner();
}

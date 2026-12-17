# Solución — Robot Operations Monitor

## Arquitectura (MVVM + Repository)

```
MainActivity ──> RobotScreen (Compose, sin lógica de datos)
     │ collectAsStateWithLifecycle()        ▲ acciones (callbacks)
     ▼                                      │
RobotViewModel ── StateFlow<RobotUiState> ──┘
     │  SavedStateHandle (filtro y búsqueda)
     ├─> RobotRepository ──> RobotApi (Retrofit + mock)   red → solo escribe en Room
     │         └──────────> RobotDao (Room)              Room = fuente de verdad observable
     └─> OperatorRepository ──> ApiClient (GET público o mock según mock_config.json)
```

| Archivo | Responsabilidad |
|---|---|
| `RobotMonitorApp.kt` | `Application` + contenedor manual de dependencias (una instancia de clientes y base). |
| `domain/Robot.kt` | Modelo de dominio, condición crítica y `OperationRules` (las 4 condiciones). |
| `data/RobotRepository.kt` | Consulta, validación de la respuesta, reemplazo atómico en Room, clasificación de errores y de resultados de operación. |
| `data/OperatorRepository.kt` | Consulta auxiliar de operador, fuera de Compose. |
| `local/RobotDatabase.kt` | DAO con `@Transaction reemplazarFlota`, tabla `sync_info`, migración 1→2. |
| `ui/RobotViewModel.kt` | Estado único observable, carga inicial, filtro, validación y envío de solicitudes. |
| `ui/RobotScreen.kt` | UI pura: dibuja el estado y comunica acciones. |

Se conservaron sin cambios `mock/`, `remote/`, los escenarios y `cambiar-mock.ps1`. No se agregaron dependencias.

## 1. Refactorización
- La UI no conoce Retrofit ni Room: recibe `RobotUiState` y emite acciones.
- `uiState` es un `StateFlow` recolectado con `collectAsStateWithLifecycle()`.
- La carga inicial se dispara en `init` del ViewModel (una vez por ViewModel: no se repite por recomposición ni rotación). `refresh()` ignora pedidos mientras hay uno en curso.

## 2. Persistencia y fallos
- Room es la única fuente que lee la UI. Una consulta exitosa reemplaza la flota completa dentro de una transacción (borrar + insertar + registrar `sync_info`). Si algo falla, se revierte todo.
- Un error de red no toca Room. Las respuestas con campos nulos, batería fuera de rango o IDs duplicados se tratan como error y no reemplazan datos.
- `sync_info` guarda la hora de la última consulta exitosa y permite distinguir, incluso tras la muerte del proceso:
  - **Carga inicial**: sin robots y sin sincronización previa.
  - **Flota vacía confirmada**: sin robots, pero con sincronización exitosa.
  - **Error sin datos**: sin robots, sin sincronización y la consulta falló.
  - **Error con datos**: hay datos (o una flota vacía confirmada) y la última consulta falló.

## 3. Filtro reactivo
- `Todos` / `Críticos` (estado `ERROR` **o** batería `< 20`). Se combina con la flota de Room, así que se recalcula ante cambios de filtro o de datos.
- Filtro y búsqueda se guardan en `SavedStateHandle`: sobreviven a la rotación y también a la muerte del proceso.

## 4. Solicitudes
- `OperationRules.motivosDeBloqueo` evalúa: IDLE, batería ≥ 20, antigüedad ≤ 30 s desde `updatedAt` y ninguna solicitud en curso. Se usa para habilitar el botón (con un reloj de 1 s) **y** de nuevo en `requestOperation`, con los datos de Room y la hora del momento de la acción.
- La verificación y la marca "en curso" se hacen en el hilo principal antes de lanzar la corrutina, lo que impide duplicados.
- Estados: en curso, aceptada (se aclara que no confirma ejecución física), rechazada explícitamente y resultado desconocido (timeout o falla de comunicación). Cualquier excepción sin respuesta interpretable se toma como desconocida, nunca como rechazo.
- Las solicitudes viven en `viewModelScope`: siguen al rotar o pasar a segundo plano. Nunca se reenvían de forma automática.

## Build Release (minificado) — trampa de versiones
Con las versiones fijas del proyecto (Lifecycle 2.8.3 + Compose UI 1.6.x del BOM 2024.06.00), `collectAsStateWithLifecycle()` obtiene `LocalLifecycleOwner` por reflexión. En Release, R8 integra la clase de Compose UI y elimina ese getter, y la regla condicional que trae la librería no se activa: la app crashea al abrir con *"CompositionLocal LocalLifecycleOwner not present"*. En Debug no ocurre. Se resolvió con una regla `-keep` incondicional en `app/proguard-rules.pro`, sin cambiar versiones ni agregar dependencias. Se verificó el APK Release en el emulador.

## Verificación en emulador (Pixel 8, API 34)
NORMAL, filtro + rotación, doble toque (1 sola POST), REJECTED, TIMEOUT de operación, HTTP_ERROR con datos, `force-stop` + reapertura con HTTP_ERROR (se conservan los datos), EMPTY, `force-stop` + TIMEOUT con flota vacía confirmada, datos borrados + HTTP_ERROR (error sin datos), muerte real del proceso en segundo plano (`am kill`) con HTTP_ERROR (se restauran filtro y datos), STALE (botón bloqueado con motivo), THRESHOLD (20 % permitido), operador MOCK y APK Release (flota, filtro, solicitud y GET público HTTPS).

## Limitaciones declaradas
- Las solicitudes operativas no se persisten tras la muerte del proceso (no se exige).
- No hay tests automatizados: el proyecto no incluye dependencias de test y la consigna pide no agregar dependencias.

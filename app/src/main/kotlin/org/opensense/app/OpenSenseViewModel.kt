package org.opensense.app

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import org.opensense.app.storage.GarageStore
import org.opensense.app.storage.Look
import org.opensense.app.vehicle.VehicleHub
import org.opensense.bluetooth.BluetoothDiscovery
import org.opensense.core.garage.GarageData
import org.opensense.core.model.PressureUnit
import org.opensense.core.model.VehicleProfile
import org.opensense.core.protocol.HeadUnitPage
import org.opensense.core.session.VehicleLink

/** What the screens read and change. The car itself lives in [VehicleHub], which outlives them. */
class OpenSenseViewModel(application: Application) : AndroidViewModel(application) {
    val hub = VehicleHub.get(application)
    val actions = hub.actions
    val connection = hub.connection
    val history = hub.history
    val memory = hub.memory
    val log = hub.log
    val bluetooth = BluetoothDiscovery(application, log)
    val garage = GarageStore.get(application)
    private val store = hub.store
    /** A screen asked for by a notification, shortcut, tile or the widget. */
    val routeRequest = MutableStateFlow<String?>(null)
    /** A short message for the bottom of the screen. */
    val said = MutableSharedFlow<String>(extraBufferCapacity = 4)

    fun save(change: (GarageData) -> GarageData, saved: () -> Unit = {}) = viewModelScope.launch { if (garage.update(change)) saved() else said.tryEmit(garage.problem.value ?: "That could not be saved.") }

    private var lookNow by mutableStateOf(store.look)
    var look: Look get() = lookNow; set(value) { store.look = value; lookNow = value }
    private var driverNow by mutableStateOf(store.driver)
    var driver: String get() = driverNow; set(value) { store.driver = value; driverNow = value }
    private var unitNow by mutableStateOf(store.pressureUnit)
    var unit: PressureUnit get() = unitNow; set(value) { store.pressureUnit = value; unitNow = value }
    private var autoNow by mutableStateOf(store.autoConnect)
    var autoConnect: Boolean get() = autoNow; set(value) { store.autoConnect = value; autoNow = value; if (value) hub.lookForCar() }
    private var startNow by mutableStateOf(store.startSource)
    var startSource: Int? get() = startNow; set(value) { store.startSource = value; startNow = value }
    val habits = store.habits
    fun changeHabits(change: org.opensense.core.control.Habits.() -> org.opensense.core.control.Habits) = store.changeHabits(change)
    /** What "My usual" stands for. What is tried out in the demo never reaches the real car. */
    private var demoUsual by mutableStateOf<org.opensense.core.control.ClimatePreset?>(null)
    fun usual(h: org.opensense.core.control.Habits) = if (hub.demoRunning.value) demoUsual else h.usual
    /** @return false while the car has not said everything that belongs to it. */
    fun keepUsual(): Boolean { val now = org.opensense.core.control.ClimatePreset.of(hub.state.value.vehicle.climate) ?: return false
        if (hub.demoRunning.value) demoUsual = now else changeHabits { copy(usual = now) }; return true }
    private var parkNow by mutableStateOf(store.autoPark)
    var autoPark: Boolean get() = parkNow; set(value) { store.autoPark = value; parkNow = value }
    private var profileNow by mutableStateOf(store.profile)
    var profile: VehicleProfile? get() = profileNow; set(value) { store.profile = value; profileNow = value }
    val welcomed get() = store.welcomed
    fun welcomeDone() { store.welcomed = true }
    private var hiddenNow by mutableStateOf(store.hiddenToday)
    val hidden: Set<String> get() = hiddenNow + hiddenDrive
    /** Findings of Car health put aside until the car is connected again. */
    var hiddenDrive by mutableStateOf(emptySet<String>()); private set
    fun hideDrive(key: String) { hiddenDrive += key }
    fun hideToday(key: String) { store.hiddenToday += key; hiddenNow = store.hiddenToday }

    init {
        // Searching for devices would disturb the connection.
        viewModelScope.launch { connection.state.map { it.inProgress }.distinctUntilChanged().collect { if (it) bluetooth.stop() else hiddenDrive = emptySet() } }
    }
    fun demo(on: Boolean) { if (on) { bluetooth.close(); hub.startDemo() } else { hub.stopDemo(); hub.lookForCar() } }
    fun search() { hub.stopDemo(); connection.disconnect(); bluetooth.start(); connection.refreshPaired() }
    fun connect(id: String) { bluetooth.stop(); hub.connect(id) }
    /** The big Connect button: the car the phone is joined to, else the only paired head unit. @return false if the user has to choose. */
    fun connectBest(): Boolean {
        hub.stopDemo(); hub.lookForCar(asked = true)
        connection.refreshPaired()
        if (connection.state.value.inProgress) return true
        val only = connection.devices.value.singleOrNull() ?: return false
        connect(only.id); return true
    }
    /** Tells the head unit which screen is open; it sends some readings only then. */
    fun showing(page: HeadUnitPage) { if (connection.state.value.link == VehicleLink.ACTIVE) connection.engine.show(page) }
    /** A screen that shows the car's health is open. */
    fun healthShown(on: Boolean) = connection.engine.showHealth(on)
    /** The screen went away. Searching stops; a car connection carries on. */
    fun background() = bluetooth.close()
    override fun onCleared() = background()
}

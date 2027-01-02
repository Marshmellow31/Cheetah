package org.opensense.app

import android.Manifest
import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.opensense.app.sos.Sos
import org.opensense.app.sos.SosService
import org.opensense.core.control.ClimatePreset
import org.opensense.core.control.isSet
import org.opensense.core.sos.SosPhase
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController

/** Drags, holds and whole flows: what a single press does not show. */
@org.robolectric.annotation.Config(sdk = [35]) class InteractionTest : OnScreen() {
    private fun vehicle() = model.hub.state.value.vehicle
    private fun tap(text: String) { compose.onAllNodes(hasClickAction() and (hasText(text) or hasContentDescription(text)))[0].apply { runCatching { performScrollTo() } }.performClick(); settle() }
    private fun shows(text: String) = compose.onAllNodes(hasText(text, substring = true) or hasContentDescription(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

    @Test fun temperatureFanAirAndSwitches() { open(phone); go("climate"); assertTrue(shows("31° outside"))
        compose.onNodeWithContentDescription("Temperature").performTouchInput { val r = width * 150 / 350f; click(Offset(width / 2f, height * 166 / 190f - r)) }; settle()
        assertEquals("the top of the dial is the middle of 17 to 32", 24.5, vehicle().climate!!.target!!, .5)
        compose.onNodeWithContentDescription("Temperature").performTouchInput { val r = width * 150 / 350f; val y = height * 166 / 190f; swipe(Offset(width / 2f, y - r), Offset(width / 2f + r * .92f, y - r * .39f), 400) }; settle()
        assertTrue("dragged to ${vehicle().climate!!.target}", vehicle().climate!!.target!! > 28)
        // Near its ends the dial runs up and down, where a drag was once not noticed at all.
        compose.onNodeWithContentDescription("Temperature").performTouchInput { val r = width * 150 / 350f; val y = height * 166 / 190f; swipe(Offset(width / 2f - r, y - 2), Offset(width / 2f - r * .97f, y - r * .24f), 300) }; settle()
        assertEquals("straight up from the cold end", 18.2, vehicle().climate!!.target!!, .6)
        compose.onNodeWithContentDescription("Temperature").performTouchInput { val r = width * 150 / 350f; val y = height * 166 / 190f; down(Offset(width / 2f, y - r)); moveTo(Offset(width / 2f + r * .2f, y - r * .1f)); moveTo(Offset(width / 2f + r * 1.5f, y - 1)); up() }; settle()
        assertEquals("off the line, still held", 32.0, vehicle().climate!!.target!!, .1)
        (1..7).forEach { tap("Fan $it"); assertEquals(it, vehicle().climate!!.fanLevel) }; tap("Fan off"); assertEquals(0, vehicle().climate!!.fanLevel)
        listOf("Face", "Both", "Feet", "Feet, glass", "Glass").forEachIndexed { i, name -> tap(name); assertEquals(name, i + 1, vehicle().climate!!.mode) }
        fun all() = vehicle().climate!!.let { listOf(it.ac, it.auto, it.econ, it.recirculate, it.rear) }
        listOf("AC", "Auto", "Eco", "Recirculate", "Rear AC").forEachIndexed { i, name -> val before = all(); tap(name); assertEquals(name, before.mapIndexed { k, on -> if (k == i) !on!! else on }, all()) }
        assertTrue("the blower at the back has its own knob", shows("Turn on the blower at the third row")) }
    @Test fun theMediaBarControlsAndOpensMedia() { open(phone); go("car"); tap("Pause"); assertEquals(false, vehicle().media!!.playing); compose.onAllNodes(hasClickAction() and hasText("98.3", substring = true))[0].performClick(); settle(); assertTrue(shows("Volume")) }
    @Test fun climateSaysWhatIsOnAndOpensMedia() { open(phone); go("climate"); assertTrue(shows("98.3 FM")); tap("Media"); assertTrue(shows("Volume")); tap("Climate"); assertTrue(shows("Cool down")) }
    @Test fun oneTapSetsTheWholeClimate() { open(phone); go("climate"); val was = ClimatePreset.of(vehicle().climate)!!; tap("My usual"); assertTrue("kept the first time", shows("Saved as your usual"))
        tap("Cool down"); settle(6_000); assertTrue("${vehicle().climate}", ClimatePreset.COOL.isSet(vehicle().climate)); tap("Clear glass"); settle(6_000); assertTrue("${vehicle().climate}", ClimatePreset.CLEAR.isSet(vehicle().climate)); tap("My usual"); settle(6_000); assertTrue("${vehicle().climate}", was.isSet(vehicle().climate))
        assertNull("the demo never reaches the real car", org.opensense.app.storage.SettingsStore(app).habits.value.usual) }
    @Test fun habitsAreKept() { open(phone); val h = { org.opensense.app.storage.SettingsStore(app).habits.value }; go("habits:drive"); tap("Remind me to take a break"); assertFalse(h().breaks); tap("Say warnings aloud"); assertFalse(h().aloud); tap("Say warnings aloud"); assertTrue(h().aloud); assertEquals("an example is spoken", "Rear left door is open", model.hub.voice.last)
        tap("Get out"); tap("Parking timer"); assertTrue(h().timer); tap("Get in"); tap("Car starts with"); tap("USB"); assertEquals(1, org.opensense.app.storage.SettingsStore(app).startSource)
        tap("Record the trip"); assertTrue("asked with a reason first", shows("Location, all the time")); tap("Not now"); assertFalse(h().trip)
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_BACKGROUND_LOCATION); tap("Record the trip"); assertTrue(h().trip) }
    @Test fun theWayHomeIsOneTap() { open(phone); go("drive"); tap("Home"); assertTrue("asked once", shows("Where to?")); compose.onNodeWithContentDescription("Home address").performTextInput("12 Lake Road"); tap("Save"); while (shadowOf(app).nextStartedActivity != null) Unit
        assertEquals("12 Lake Road", model.habits.value.home); tap("Home"); assertEquals("google.navigation:q=12%20Lake%20Road", shadowOf(app).nextStartedActivity.dataString); tap("Petrol"); assertEquals("geo:0,0?q=petrol+pump", shadowOf(app).nextStartedActivity.dataString); tap("Parking"); assertEquals("geo:0,0?q=parking", shadowOf(app).nextStartedActivity.dataString)
        model.routeRequest.value = "go:home"; settle(); assertEquals("google.navigation:q=12%20Lake%20Road", shadowOf(app).nextStartedActivity.dataString) }
    @Test fun deletingEverythingTakesTheAddressesToo() { open(phone); model.changeHabits { copy(home = "12 Lake Road", work = "Office", directions = true) }; go("backup"); tap("Delete everything"); compose.onAllNodesWithText("Delete everything").let { it[it.fetchSemanticsNodes().size - 1] }.performClick(); settle(2_000); val h = org.opensense.app.storage.SettingsStore(app).habits.value; assertEquals("", h.home + h.work); assertFalse(h.directions) }
    @Test fun theFirstStartAsksAndGoesOn() { open(phone, demo = false); model.routeRequest.value = "welcome"; settle(); assertTrue(shows("no internet access at all")); shadowOf(app).grantPermissions(*model.bluetooth.requiredPermissions(), Manifest.permission.POST_NOTIFICATIONS); tap("Connect my car"); assertTrue(shows("Start the car")) }

    // ---- Notifications about getting out ----
    private fun notes() = shadowOf(org.opensense.app.Notices.manager(app)).allNotifications.map { it.extras.getCharSequence("android.title").toString() to it }
    private fun press(note: android.app.Notification, label: String) { val button = note.actions.first { it.title == label }.actionIntent; org.opensense.app.NoticeReceiver().onReceive(app, shadowOf(button).savedIntent); settle() }
    @Test fun whatWasLeftOpenIsToldAndPutAway() { open(phone, demo = false); shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS); org.opensense.app.Notices.left(app, listOf("Rear left door"), true)
        assertEquals(setOf("Rear left door was open", "Your lights were still on"), notes().map { it.first }.toSet()); press(notes().first { "door" in it.first }.second, "It’s closed"); assertEquals(listOf("Your lights were still on"), notes().map { it.first }) }
    @Test fun theParkingTimerCallsAndStops() { open(phone, demo = false); shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS); val alarms = shadowOf(app.getSystemService(android.app.AlarmManager::class.java)); org.opensense.app.Notices.askTimer(app); press(notes().single().second, "1 hour")
        assertTrue(notes().single().first, notes().single().first.startsWith("Parking until")); val alarm = alarms.scheduledAlarms.single { shadowOf(it.operation).savedIntent.action == "OVER" }; val ahead = (alarm.triggerAtTime - System.currentTimeMillis()) / 60_000; assertTrue("$ahead", ahead in 44..45)
        org.opensense.app.NoticeReceiver().onReceive(app, shadowOf(alarm.operation).savedIntent); assertTrue(notes().single().first, "of parking left" in notes().single().first); org.opensense.app.Notices.askTimer(app); press(notes().single().second, "30 min"); press(notes().single().second, "Stop the timer"); assertTrue(alarms.scheduledAlarms.none { shadowOf(it.operation).savedIntent.action == "OVER" }); assertTrue(notes().isEmpty()) }
    @Test fun aVariantWithoutTyreSensorsSaysSo() { open(phone, demo = false); model.profile = org.opensense.core.model.VehicleProfile("W7"); settle(); go("tyres"); assertTrue(shows("built without tyre sensors")) }
    @Test fun theWordsBesideASwitchWorkToo() { open(phone); go("notify"); val was = model.garage.data.value.warnings.service; compose.onNodeWithText("Service due").performTouchInput { click() }; Thread.sleep(200); settle(); assertEquals(!was, model.garage.data.value.warnings.service) }
    @Test fun aDriveOfNoDistanceIsNotKept() { val drive = { km: Double -> org.opensense.core.model.LiveEcoSense(40, null, km, null, null, null, null, null, null, null, null) }; open(phone, demo = false); val had = model.memory.drives.value.size
        model.memory.rememberDrive(drive(0.0), 1); assertEquals(had, model.memory.drives.value.size)
        model.memory.rememberDrive(drive(3.0), 2); assertEquals(had + 1, model.memory.drives.value.size) }

    @Test fun soundSourcesVolumeAndHolding() { open(phone); go("media")
        listOf("USB" to 1, "AUX" to 2, "Bluetooth" to 3, "Radio" to 4, "CD" to 5, "iPod" to 0).forEach { (name, code) -> tap(name); assertEquals(name, code, vehicle().media!!.source) }
        tap("Pause"); assertEquals(false, vehicle().media!!.playing); tap("Play"); assertEquals(true, vehicle().media!!.playing)
        tap("Next"); assertEquals("Next sample track", vehicle().media!!.title); tap("Previous"); assertEquals("Sample track", vehicle().media!!.title)
        // Held, it must run through the track and not also skip it.
        tap("Pause"); compose.onNodeWithContentDescription("Next").performTouchInput { down(center) }; settle(1_500)
        assertEquals("running", true, vehicle().media!!.playing); compose.onNodeWithContentDescription("Next").performTouchInput { up() }; settle()
        assertEquals("Sample track", vehicle().media!!.title)
        compose.onNodeWithContentDescription("Volume").performTouchInput { click(Offset(width * .5f, centerY)) }; settle(); assertEquals(15, vehicle().media!!.volume)
        compose.onNodeWithContentDescription("Volume").performTouchInput { swipe(Offset(width * .5f, centerY), Offset(width * .8f, centerY), 400) }; settle(); assertEquals(24, vehicle().media!!.volume) }

    @Test fun radioStations() { open(phone); go("radio")
        listOf("91.1", "93.5", "98.3", "101.4", "104.0", "107.8").forEachIndexed { i, name -> tap(name); assertEquals(name, vehicle().media!!.station); assertEquals(i + 1, vehicle().media!!.preset) }
        compose.onAllNodes(hasClickAction() and hasText("93.5"))[0].performTouchInput { longClick() }; settle(); assertTrue(shows("Asked the car to save")); assertEquals(2, vehicle().media!!.preset)
        tap("Mute"); assertEquals(6, vehicle().media!!.playback); tap("Unmute"); assertEquals(5, vehicle().media!!.playback); tap("FM 1"); assertEquals(2, vehicle().media!!.radioBand) }

    // ---- Car health ----
    private fun first() { open(phone); model.hub.changeHealth { org.opensense.core.model.HealthSetup() }; settle() }
    @Test fun healthIsAskedComparedAndSaved() { first(); assertTrue(shows("Set up")); tap("Set up"); assertTrue(shows("Can your car") && shows("Beta")); shoot("health-ask"); compose.onAllNodes(hasClickAction() and hasText("Ask the car"))[0].performClick(); settle(600); assertTrue(shows("Asking your car")); shoot("health-asking"); settle(3_000); settle()
        assertTrue(shows("It answered")); shoot("health-compare"); assertTrue(shows("5 left to compare")); compose.onNode(hasClickAction() and hasText("Save as normal")).assertIsNotEnabled()
        assertTrue(shows("Over half")); tap("Fuel Different"); assertTrue("another meaning is offered", shows("Nearly full")); tap("Fuel Same"); tap("Engine speed Same"); tap("Temperature Same"); repeat(4) { if (!shows("1 left")) tap("Odometer Different") }; assertTrue(shows("1 left")); tap("Dashboard No"); assertTrue(shows("Fix the lit lamp")); compose.onNode(hasClickAction() and hasText("Save as normal")).assertIsNotEnabled()
        tap("Dashboard Yes"); assertTrue(shows("What did not match stays hidden")); shoot("health-compared"); tap("Save as normal"); assertTrue(shows("No fault found") && shows("1 lamp is not known")); shoot("health-saved")
        val v = org.opensense.core.model.HealthView(vehicle().health!!, model.hub.health.value.normal!!); assertEquals(820, v.rpm); assertEquals(88, v.temperature); assertEquals(62 / 70.0, v.fuel!!, .001); assertNull("said to be wrong", v.odometer)
        assertNull("the demo teaches nothing about the real car", model.memory.health.value.normal) }
    @Test fun theLabelsOnTheCarOpenTheirPart() { open(phone); listOf("Engine 88°" to "Oil pressure", "14.1 V" to "Charge lamp", "Fuel 62%" to "Water in fuel", "Brakes good" to "Brake fluid").forEach { (label, fact) -> go("health"); tap(label); assertTrue(label, shows(fact)) }; tap("Battery"); assertTrue(shows("Charge lamp")); tap("Back"); assertTrue(shows("Everything looks fine")) }
    @Test fun healthAlertsAreSwitchedAndAnExampleIsShown() { open(phone); go("healthalerts"); tap("Water in fuel"); Thread.sleep(200); settle(); assertFalse(model.garage.data.value.warnings.health.water); assertTrue(model.garage.data.value.warnings.health.airbag); tap("See an example"); assertTrue(shows("Do not open the coolant cap")); assertTrue("labelled", shows("Example")); tap("Garages nearby"); assertEquals("geo:0,0?q=car+repair", shadowOf(app).nextStartedActivity.dataString) }
    @Test fun whatIsNormalSurvivesARestart() { open(phone, demo = false); val normal = org.opensense.core.control.DemoCar.NORMAL; model.memory.rememberHealth { org.opensense.core.model.HealthSetup(true, normal, true) }; assertEquals(normal, org.opensense.app.vehicle.CarMemory(app).health.value.normal); model.memory.forget(); assertNull(org.opensense.app.vehicle.CarMemory(app).health.value.normal) }
    @Test fun aW7ShowsHealthInsteadOfTyresUntilTheCarStaysSilent() { open(phone, demo = false); model.profile = org.opensense.core.model.VehicleProfile("W7"); settle(); fun cell(name: String) = compose.onAllNodes(hasClickAction() and hasText(name)).fetchSemanticsNodes().isNotEmpty()
        assertTrue(cell("Health") && !cell("Tyres")); model.memory.rememberHealth { it.copy(answered = false) }; settle(); assertTrue(!cell("Health") && cell("Tyres")); go("link"); assertTrue(shows("Did not answer")) }
    @Test fun aHotEngineIsShownEverywhere() { open(phone); hot(); assertTrue(shows("Engine is too hot") && shows("Too hot")); shoot("health-hot-car"); line(); assertTrue(shows("Do not open the coolant cap")); shoot("health-hot"); go("health"); shoot("health-hot-now"); go("drive"); assertTrue(shows("Engine is too hot")); shoot("health-hot-drive"); assertFalse("no gear advice while the car must stop", shows("Shift to"))
        go("warnings"); assertTrue(shows("What to do")); go("car"); line(); tap("Hide this drive"); assertFalse("hidden from the line", compose.onAllNodes(hasClickAction() and hasText("Engine is too hot", substring = true)).fetchSemanticsNodes().isNotEmpty()) }
    private fun line() { compose.onAllNodes(hasClickAction() and hasText("Engine is too hot", substring = true))[0].performClick(); settle() }
    @Test fun onATabletTheListsStandBesideTheCar() { open("w1200dp-h740dp-land-320dpi"); go("healthlist"); assertTrue(shows("Engine speed") && shows("Air filter")); go("healthalerts"); assertTrue(shows("Airbag lamp") && shows("See an example")); go("drive"); hot(); shoot("tabl-hot-drive") }
    @Test fun sidewaysDriveKeepsTheWordsOffTheDial() { open("w830dp-h364dp-land-440dpi"); go("drive"); hot(); shoot("land-hot-drive") }
    private fun hot() { val demo = model.hub.javaClass.getDeclaredField("demo").apply { isAccessible = true }.get(model.hub) as org.opensense.core.control.DemoCar; val field = demo.javaClass.getDeclaredField("mutable").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST") val state = field.get(demo) as kotlinx.coroutines.flow.MutableStateFlow<org.opensense.core.session.VehicleLinkState>; val h = org.opensense.core.model.HealthItem.TEMPERATURE
        state.value = state.value.let { s -> s.copy(vehicle = s.vehicle.copy(speed = 64, health = s.vehicle.health!!.let { it.copy(raw = it.raw + (h to 152) + (org.opensense.core.model.HealthItem.RPM to 2300) + (org.opensense.core.model.HealthItem.GEAR to 4) + (org.opensense.core.model.HealthItem.SUGGESTED to 5), topSuggested = 5) })) }; settle() }

    /** A page once squeezed itself into the window, so nothing below could be reached. */
    @Test fun aLongPageScrollsOnAPhoneHeldSideways() { open(layouts[1].second); go("owner"); compose.onNode(hasClickAction() and hasText("Call Mahindra care", substring = true)).performScrollTo().assertIsDisplayed().performClick(); settle()
        assertEquals("tel:18002096006", shadowOf(app).nextStartedActivity.dataString) }
    @Test fun limitsAreDraggedAndKept() { open(phone); go("notify"); tap("Speed"); Thread.sleep(150); settle(); assertTrue(model.garage.data.value.warnings.speed); val before = model.garage.data.value.warnings
        listOf("Tyre pressure", "Range left", "Speed").forEach { name -> compose.onAllNodes(hasContentDescription(name, substring = true) and SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsActions.SetProgress))[0].apply { performScrollTo(); performTouchInput { click(Offset(width * .95f, centerY)) } }; settle(); Thread.sleep(150); settle() }
        val after = model.garage.data.value.warnings; assertTrue("$after", after.tyrePsi > before.tyrePsi && after.lowRangeKm > before.lowRangeKm && after.speedLimitKmh > before.speedLimitKmh) }

    @Test fun aFillUpAReminderAndAFavouriteAreSaved() { open(phone); go("fueladd")
        val fields = compose.onAllNodes(hasSetTextAction()); fields[0].performTextInput("40"); fields[1].performTextInput("4000"); fields[2].performTextInput("88000"); settle(); tap("Save"); Thread.sleep(200); settle()
        assertEquals(40.0, model.garage.data.value.fuel.maxBy { it.odometerKm }.litres, .01); assertEquals(400_000L, model.garage.data.value.fuel.maxBy { it.odometerKm }.costMinor)
        go("reminderadd"); val had = model.garage.data.value.reminders.size; tap("Save reminder"); Thread.sleep(200); settle(); assertEquals(had + 1, model.garage.data.value.reminders.size) }

    // ---- SOS. Robolectric records services and messages; nothing leaves the computer. ----
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private fun service(): ServiceController<SosService> { val intent = generateSequence { shadowOf(app).nextStartedService }.first { it.component?.className == SosService::class.java.name }; return Robolectric.buildService(SosService::class.java, intent).create().startCommand(0, 1) }
    private fun pass(running: ServiceController<SosService>) { generateSequence { shadowOf(app).nextStartedService }.filter { it.component?.className == SosService::class.java.name }.toList().forEach { running.withIntent(it).startCommand(0, 2) }; settle() }
    private fun seconds(n: Int) = repeat(n) { settle(1_000) }
    private fun ready() { open(phone); shadowOf(app).clearStartedServices(); while (shadowOf(app).nextStartedActivity != null) Unit }
    /** The next message handed to the phone's messages app, if any. */
    private fun message(): Intent? = generateSequence { shadowOf(app).nextStartedActivity }.firstOrNull { it.action == Intent.ACTION_SENDTO }
    private fun hold(millis: Long) { val button = compose.onNodeWithContentDescription("SOS. Hold for two seconds"); compose.mainClock.autoAdvance = false; button.performTouchInput { down(center) }
        repeat((millis / 100).toInt()) { shadowOf(android.os.Looper.getMainLooper()).idle(); compose.mainClock.advanceTimeBy(100) }; shadowOf(android.os.Looper.getMainLooper()).idle(); runCatching { button.performTouchInput { up() } }; compose.mainClock.advanceTimeBy(100); compose.mainClock.autoAdvance = true; settle(300) }

    @Test fun sosNeedsAFullHoldThenOpensTheMessage() { ready(); go("sos")
        hold(500); assertNull("a short touch must not start it", shadowOf(app).peekNextStartedService()); assertTrue(shows("Too short"))
        hold(2_300); val s = service(); settle(); assertEquals(SosPhase.COUNTDOWN, Sos.state.value.phase); assertTrue(shows("You press Send")); assertNull(message())
        shoot("sos-count"); seconds(13); assertEquals(SosPhase.RUNNING, Sos.state.value.phase); shoot("sos-running")
        val sent = message()!!; val to = android.net.Uri.decode(sent.dataString); assertTrue(to, to.startsWith("smsto:") && "+91 00000 00001" in to && "+91 00000 00002" in to)
        val said = sent.getStringExtra("sms_body")!!; assertTrue(said, said.contains("I need help") && said.contains("MH 00 AA 0000")); assertNull("opened once, not again and again", message())
        assertTrue("never claims it was sent", shows("Press Send in") && shows("can’t see whether it was sent")); compose.onAllNodes(hasClickAction() and hasText("Open"))[1].performClick(); settle(); assertEquals("smsto:+91 00000 00002", android.net.Uri.decode(message()!!.dataString))
        tap("I’m safe"); pass(s); assertEquals(SosPhase.SAFE, Sos.state.value.phase); shoot("sos-safe"); tap("Tell them I’m safe"); assertTrue(message()!!.getStringExtra("sms_body")!!.contains("safe now")) }
    @Test fun sosOffersTheNewPlaceAfterMoving() { ready(); go("sos"); hold(2_300); service(); seconds(13); message(); val here = org.opensense.core.sos.SosPlace(18.5, 73.8, 8f, System.currentTimeMillis())
        Sos.mutable.value = Sos.state.value.copy(place = here); seconds(3); assertTrue("the first message had no place", shows("Send new location")); tap("Send new location"); val said = message()!!.getStringExtra("sms_body")!!; assertTrue(said, "I'm now here" in said && "18.50000,73.80000" in said); assertTrue(shows("Open it again")) }
    @Test fun sosToOnePersonOnly() { ready(); go("sos"); tap("Everyone"); assertTrue(shows("Only Contact one")); hold(2_300); service(); seconds(13)
        assertEquals(listOf("Contact one"), Sos.state.value.contacts.map { it.contact.name }); assertEquals("smsto:+91 00000 00001", android.net.Uri.decode(message()!!.dataString)) }
    @Test fun sosBackToEveryone() { ready(); go("sos"); tap("Everyone"); tap("Only Contact one"); assertTrue(shows("Everyone")); hold(2_300); service(); seconds(13); assertEquals(2, Sos.state.value.contacts.size) }
    @Test fun cancellingTheCountdownOpensNothing() { ready(); go("sos"); hold(2_300); val s = service(); seconds(4); tap("Cancel"); pass(s); seconds(12)
        assertEquals(SosPhase.IDLE, Sos.state.value.phase); assertNull(message()); assertTrue(shows("Hold for 2 seconds")) }
    @Test fun practiceOpensNothing() { ready(); go("sosset"); tap("Practise without sending"); service(); seconds(14)
        assertEquals(SosPhase.RUNNING, Sos.state.value.phase); assertTrue(shows("Practice")); assertNull(message()) }

    // ---- What the car starts with ----
    @Test fun theStartingSoundCanBeChosen() { open(phone); val store = org.opensense.app.storage.SettingsStore(app); assertEquals("Bluetooth unless changed", 3, store.startSource); go("settings"); tap("Car starts with"); shoot("starts-with"); tap("USB"); assertEquals(1, store.startSource); assertTrue(shows("USB"))
        tap("Car starts with"); tap("Whatever was on"); assertNull(store.startSource); assertTrue(shows("Whatever was on")) }

    // ---- Updating from an older version ----
    @Test fun theNewestVersionIsOneTapAway() { open(phone); go("settings"); while (shadowOf(app).nextStartedActivity != null) Unit; tap("Look for a new version"); assertEquals("https://github.com/Marshmellow31/Cheetah/releases/latest", shadowOf(app).nextStartedActivity.dataString) }
    /** What 0.6.1 left on the phone, read by this version. */
    @Test fun anUpdateKeepsWhatWasSaved() {
        val old = app.getSharedPreferences("opensense_settings", 0)
        old.edit().putString("look", "LIGHT").putBoolean("welcomed", true).putString("pressure_unit", "BAR").putString("variant", "W7").putBoolean("auto_connect", false).putBoolean("auto_park", true).putBoolean("share_diagnostics", true).putString("install_id", "x").commit()
        val now = org.opensense.app.storage.SettingsStore(app)
        assertEquals(org.opensense.app.storage.Look.LIGHT, now.look); assertTrue(now.welcomed); assertEquals(org.opensense.core.model.PressureUnit.BAR, now.pressureUnit); assertEquals("W7", now.profile!!.variant); assertFalse(now.autoConnect); assertTrue(now.autoPark)
        assertFalse("what reports used is cleared", old.contains("install_id") || old.contains("share_diagnostics")) }
    /** Android refuses an update with another name or a lower number. Every release since 0.6.0 must be replaceable. */
    @Test fun thisVersionInstallsOverTheLastOne() { val info = app.packageManager.getPackageInfo(app.packageName, 0); assertEquals("org.opensense.app", info.packageName); assertTrue("${info.longVersionCode}", info.longVersionCode > 9) }

    // ---- Speed and what the app may do ----
    private fun fix(metresPerSecond: Float) = android.location.Location("gps").apply { latitude = 18.5; longitude = 73.8; accuracy = 5f; speed = metresPerSecond; time = System.currentTimeMillis(); elapsedRealtimeNanos = android.os.SystemClock.elapsedRealtimeNanos() }
    private fun drive(metresPerSecond: Float) { shadowOf(app.getSystemService(android.location.LocationManager::class.java)).simulateLocation(fix(metresPerSecond)); settle(1_000) }
    @Test fun theSpeedFollowsThePhoneEvenWithoutTheCar() { open(phone, demo = false); shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION); shadowOf(app.getSystemService(android.location.LocationManager::class.java)).setProviderEnabled("gps", true)
        go("drive"); assertTrue(shows("Looking for GPS")); drive(.4f); assertTrue("standing still", compose.onAllNodes(hasText("0")).fetchSemanticsNodes().isNotEmpty()); listOf(10f to "36", 16.7f to "60", 25f to "90", 0f to "0").forEach { (speed, text) -> drive(speed); assertTrue("$speed m/s", compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()); if (text == "60") shoot("drive-gps") }
        settle(9_000); assertTrue("an old speed is not kept", shows("Looking for GPS")); go("car"); assertNull(org.opensense.app.garage.PhoneSpeed.kmh.value) }
    /** Play Protect stops a download from the web that asks for any of the first five, and without the last nothing can leave the phone. */
    @Test fun theAppAsksForNothingThatBlocksItsInstallation() { val asks = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS or PackageManager.GET_SERVICES); val all = asks.requestedPermissions!!.toList()
        listOf("SEND_SMS", "READ_SMS", "RECEIVE_SMS", "RECEIVE_MMS", "READ_CALL_LOG", "REQUEST_INSTALL_PACKAGES", "SYSTEM_ALERT_WINDOW", "INTERNET").forEach { assertFalse(it, "android.permission.$it" in all) }
        asks.services!!.forEach { assertFalse(it.name, it.permission in listOf("android.permission.BIND_NOTIFICATION_LISTENER_SERVICE", "android.permission.BIND_ACCESSIBILITY_SERVICE")) } }
}

package com.cstone.nightfall.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.cstone.nightfall.audio.Recordings
import com.cstone.nightfall.connect.Connections
import com.cstone.nightfall.connect.Reporter
import com.cstone.nightfall.connect.Target
import com.cstone.nightfall.data.Tonight
import com.cstone.nightfall.playback.PlayState
import com.cstone.nightfall.playback.Player
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Every setting in one place, in the order people look for them: how loud, how long, where, what it
 * sounds like, then the automation side. Tonight and Routine keep shortcuts into the same values.
 */
@Composable
fun SettingsScreen(
  state: PlayState,
  tonight: Tonight,
  onChange: (Tonight) -> Unit,
  onTimer: () -> Unit,
  onOutput: () -> Unit,
  onHomeAssistant: () -> Unit,
  onN8n: () -> Unit,
) {
  val context = LocalContext.current
  // Permissions and connections change outside this screen, so look again every few seconds.
  val refresh = remember { mutableIntStateOf(0) }
  LaunchedEffect(Unit) {
    while (true) {
      delay(3_000)
      refresh.intValue++
    }
  }
  val tick = refresh.intValue
  val background = remember(tick) { batteryOpen(context) }
  val notifications = remember(tick) { notificationsOn(context) }
  val haReady = remember(tick) { Connections.haTarget(context) != null }
  val n8nReady = remember(tick) { Connections.n8nTarget(context) != null }
  val last = remember(tick) { Connections.lastStart(context) }
  var remote by remember { mutableStateOf(Connections.remoteAllowed(context)) }
  var recordings by remember { mutableStateOf(Recordings.wanted(context)) }

  Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Text("Settings", style = style(28, FontWeight.ExtraBold))

    Section("Volume at start")
    PhoneVolumeRows(tonight, onChange)
    LevelRow(
      label = "Nightfall sound level",
      value = if (state.active) state.soundLevel else tonight.gain,
      range = 5f..100f,
      description = "Nightfall sound level",
    ) { level ->
      if (state.active) Player.setSoundLevel(level) else onChange(tonight.copy(gain = level))
    }
    Note("How loud Nightfall's own sounds are, under the phone volume. Changes while sound plays are heard right away.")
    LevelRow(
      label = "Guided voice",
      value = if (state.active) state.voiceLevel else tonight.voiceLevel,
      range = 5f..100f,
      description = "Guided voice level",
    ) { level ->
      if (state.active) Player.setVoiceLevel(level) else onChange(tonight.copy(voiceLevel = level))
    }

    Section("Timer")
    NavRow(
      "Sleep timer",
      if (tonight.minutes == 0) "No timer" else "${minutesLabel(tonight.minutes)}, ${tonight.fadeMinutes} min fade",
      onTimer,
    )

    Section("Play on")
    NavRow("Output", tonight.speaker?.name ?: outputName(context, tonight.outputId), onOutput)
    if (tonight.speaker != null) {
      Note("Nightfall doesn't change a Wi-Fi speaker's own volume. Set that in the speaker's app.")
    }

    Section("Sounds")
    SwitchRow("Use real recordings", recordings, onText = "Recorded", offText = "Generated") {
      recordings = !recordings
      Recordings.setEnabled(context, recordings)
    }
    Note(
      "Ocean, creek, fire, crickets, frogs, forest birds, wind in trees and rain on a tent are real recordings " +
        "that repeat each minute. Switch this off to hear the generated versions, which never repeat. " +
        "It applies from the next time a sound starts.",
    )
    SwitchRow("Keep tonight's mix under guided sessions", tonight.mixUnderGuided) {
      onChange(tonight.copy(mixUnderGuided = !tonight.mixUnderGuided))
    }

    Section("Automation")
    SwitchRow("Allow remote control", remote) {
      remote = !remote
      Connections.setRemoteAllowed(context, remote)
    }
    Note("When off, Home Assistant and n8n can't start or control Nightfall.")
    NavRow("Home Assistant", if (haReady) "Set up" else "Not set up", onHomeAssistant)
    NavRow("n8n", if (n8nReady) "Set up" else "Not set up", onN8n)
    AutomationKeyRows(context)
    Heading("Phone permissions")
    Card(Modifier.fillMaxWidth()) {
      PermissionRow("Background start", background) { askToRemoveBatteryLimits(context) }
      PermissionRow("Notifications", notifications) {
        context.startActivity(
          Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
        )
      }
      Fact("Last automatic start", last.ifEmpty { "None yet" })
    }
    OutlineButton("Play a 15 second test") { Player.start(context, 15) }
  }
}

/** The phone's own media volume, set at each start so a level left loud or muted can't spoil the night. */
@Composable
private fun PhoneVolumeRows(tonight: Tonight, onChange: (Tonight) -> Unit) {
  SwitchRow("Set phone volume at start", tonight.setPhoneVolume) {
    onChange(tonight.copy(setPhoneVolume = !tonight.setPhoneVolume))
  }
  if (tonight.setPhoneVolume) {
    LevelRow(
      label = "Phone volume",
      value = tonight.phoneVolume,
      range = 5f..100f,
      description = "Phone volume at start",
    ) { onChange(tonight.copy(phoneVolume = it)) }
  }
  Note(
    if (tonight.setPhoneVolume) {
      "Every start sets the phone's media volume first, including starts from an automation. " +
        "If you change the volume while it plays, that becomes the level for later nights. " +
        "Otherwise it goes back to what it was when the session ends."
    } else {
      "Off: Nightfall plays at whatever volume the phone was left on, and nothing is saved for the next night."
    },
  )
}

@Composable
private fun AutomationKeyRows(context: Context) {
  Heading("Automation key")
  Note("Commands sent to this app must include this key.")
  OutlineButton("Copy start command") { copy(context, Connections.startCommand(context)) }
  OutlineButton("Copy key") { copy(context, Connections.automationKey(context)) }
  Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
    TextAction("Make a new key", Muted) {
      Connections.newAutomationKey(context)
      toast(context, "New key made. Update your automations.")
    }
  }
}

/** Home Assistant's fields, with the steps to connect it. Every field saves as it's typed. */
@Composable
fun HomeAssistantScreen(onBack: () -> Unit) {
  val context = LocalContext.current
  var url by remember { mutableStateOf(Connections.get(context, Connections.HA_URL)) }
  var webhook by remember { mutableStateOf(Connections.get(context, Connections.HA_WEBHOOK)) }
  var help by remember { mutableStateOf(false) }
  ConnectionPage("Home Assistant", onBack) {
    SectionHeading("Send events to Home Assistant", "How to connect Home Assistant") { help = true }
    Note("Optional. Nightfall tells Home Assistant when it starts, stops or fails.")
    Field("Server URL", url, "http://homeassistant.local:8123") { url = it; Connections.set(context, Connections.HA_URL, it) }
    Field("Webhook ID", webhook, secret = true) { webhook = it; Connections.set(context, Connections.HA_WEBHOOK, it) }
    OutlineButton("Test Home Assistant") { test(context, Connections.haTarget(context)) }
    OutlineButton("Copy start command") { copy(context, Connections.startCommand(context)) }
  }
  if (help) {
    HelpDialog(
      title = "Connect Home Assistant",
      onCopy = { copy(context, Connections.startCommand(context)) },
      onClose = { help = false },
    ) {
      HelpHeading("Start Nightfall from Home Assistant")
      Step(1, "Install the Home Assistant Companion app on this phone and sign in.")
      Step(2, "In Nightfall, allow background start under Settings, Phone permissions.")
      Step(3, "Tap Copy start command below, and paste it into a script or automation as a YAML action.")
      Step(4, "Replace YOUR_PHONE with your phone's name. Look for notify.mobile_app_ in Home Assistant's list of actions.")
      HelpHeading("See what Nightfall is doing (optional)")
      Step(5, "Create an automation with a Webhook trigger, and allow POST.")
      Step(6, "Copy the webhook ID into Webhook ID here, and enter your server URL.")
      Step(7, "If this phone leaves your home network, turn off \"Only accessible from the local network\" on the trigger, and use a URL that works away from home.")
      Step(8, "Tap Test Home Assistant. The automation should run, and the event name is in trigger.json.event.")
    }
  }
}

/** n8n's fields, with the steps to connect it. Every field saves as it's typed. */
@Composable
fun N8nScreen(onBack: () -> Unit) {
  val context = LocalContext.current
  var url by remember { mutableStateOf(Connections.get(context, Connections.N8N_URL)) }
  var header by remember { mutableStateOf(Connections.get(context, Connections.N8N_HEADER)) }
  var value by remember { mutableStateOf(Connections.get(context, Connections.N8N_VALUE)) }
  var help by remember { mutableStateOf(false) }
  ConnectionPage("n8n", onBack) {
    SectionHeading("Send events to n8n", "How to connect n8n") { help = true }
    Note("Optional. Nightfall tells n8n when it starts, stops or fails.")
    Field("Webhook URL", url, "https://example.com/webhook/nightfall") { url = it; Connections.set(context, Connections.N8N_URL, it) }
    Field("Header name, if needed", header) { header = it; Connections.set(context, Connections.N8N_HEADER, it) }
    Field("Header value", value, secret = true) { value = it; Connections.set(context, Connections.N8N_VALUE, it) }
    OutlineButton("Test n8n") { test(context, Connections.n8nTarget(context)) }
  }
  if (help) {
    HelpDialog(
      title = "Connect n8n",
      onCopy = { copy(context, Connections.startCommand(context)) },
      onClose = { help = false },
    ) {
      HelpHeading("See what Nightfall is doing")
      Step(1, "Add a Webhook node to a workflow, and set the method to POST.")
      Step(2, "Publish the workflow, then copy the Production URL into Webhook URL here.")
      Step(3, "If your webhook checks a header, enter the header name and value here.")
      Step(4, "Tap Test n8n. The workflow should run, and the event name is in body.event.")
      HelpHeading("Start Nightfall from n8n")
      Step(5, "n8n can't reach this phone directly, so it sends the command through Home Assistant.")
      Step(6, "Install the Companion app on this phone and allow background start.")
      Step(7, "Add a Home Assistant node that calls the notify.mobile_app_ action for your phone.")
      Step(8, "Tap Copy start command below, and use its message and data values in that node.")
    }
  }
}

@Composable
private fun ConnectionPage(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
  Column(
    Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding(),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    TopBar(title, onBack)
    content()
  }
}

private fun toast(context: Context, text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()

private fun copy(context: Context, text: String) {
  context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Nightfall", text))
  toast(context, "Copied")
}

private fun test(context: Context, target: Target?) {
  if (target == null) {
    toast(context, "Fill in the details first")
    return
  }
  Reporter.test(context, target) { code ->
    Handler(Looper.getMainLooper()).post {
      toast(context, if (code in 200..299) "${target.name} connected" else "${target.name} failed (${if (code < 0) "no connection" else "HTTP $code"})")
    }
  }
}

@Composable
private fun Section(text: String) {
  Text(text, Modifier.padding(top = 12.dp), style = style(18, FontWeight.ExtraBold))
}

@Composable
private fun Note(text: String) {
  Text(text, style = style(13, color = Muted))
}

@Composable
private fun SwitchRow(text: String, on: Boolean, onText: String = "On", offText: String = "Off", onClick: () -> Unit) {
  Card(Modifier.fillMaxWidth().heightIn(min = 64.dp), onClick = onClick) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(text, Modifier.weight(1f), style = style(15, FontWeight.SemiBold))
      Text(if (on) onText else offText, style = style(14, FontWeight.ExtraBold, if (on) Glow else Faint))
    }
  }
}

@Composable
private fun NavRow(title: String, value: String, onClick: () -> Unit) {
  Card(Modifier.fillMaxWidth().heightIn(min = 64.dp), onClick = onClick) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      Column(Modifier.weight(1f)) {
        Text(title, style = style(15, FontWeight.SemiBold))
        Text(value, style = style(13, color = Muted), maxLines = 1)
      }
      Glyph(Icons.NEXT, 20.dp, Faint)
    }
  }
}

/** Keeps the thumb under the finger while a change travels to the service and back. */
@Composable
private fun LevelRow(label: String, value: Int, range: ClosedFloatingPointRange<Float>, description: String, onChange: (Int) -> Unit) {
  var dragging by remember { mutableStateOf<Float?>(null) }
  val shown = dragging ?: value.toFloat()
  Column {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(label, Modifier.weight(1f), style = style(15, FontWeight.Bold))
      Text("${shown.roundToInt()}%", style = style(15, FontWeight.Bold, Glow))
    }
    Slider(
      value = shown,
      onValueChange = {
        dragging = it
        onChange(it.roundToInt())
      },
      onValueChangeFinished = { dragging = null },
      valueRange = range,
      modifier = Modifier.heightIn(min = 44.dp).semantics { contentDescription = description },
      colors = SliderDefaults.colors(thumbColor = Glow, activeTrackColor = Glow, inactiveTrackColor = Line),
    )
  }
}

@Composable
private fun PermissionRow(text: String, ok: Boolean, onFix: () -> Unit) {
  Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    Glyph(if (ok) Icons.CHECK else Icons.CROSS, 20.dp, if (ok) Glow else Faint)
    Text(text, Modifier.weight(1f), style = style(14, FontWeight.SemiBold, if (ok) Ink else Muted))
    if (!ok) TextAction("Allow", onClick = onFix)
  }
}

@Composable
private fun SectionHeading(text: String, helpLabel: String, onHelp: () -> Unit) {
  Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(text, Modifier.weight(1f), style = style(18, FontWeight.ExtraBold))
    IconAction(Icons.INFO, helpLabel, Glow, onHelp)
  }
}

@Composable
private fun HelpHeading(text: String) {
  Text(text, Modifier.padding(top = 8.dp), style = style(15, FontWeight.ExtraBold))
}

@Composable
private fun Step(number: Int, text: String) {
  Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    Text("$number", style = style(14, FontWeight.ExtraBold, Glow, line = 21))
    Text(text, style = style(14, color = Muted, line = 21))
  }
}

@Composable
private fun HelpDialog(title: String, onCopy: () -> Unit, onClose: () -> Unit, steps: @Composable () -> Unit) {
  AlertDialog(
    onDismissRequest = onClose,
    containerColor = Panel,
    title = { Text(title, style = style(20, FontWeight.ExtraBold)) },
    text = {
      Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        steps()
      }
    },
    confirmButton = { TextAction("Close", onClick = onClose) },
    dismissButton = { TextAction("Copy start command", Muted, onCopy) },
  )
}

@Composable
private fun Field(label: String, value: String, hint: String = "", secret: Boolean = false, onChange: (String) -> Unit) {
  OutlinedTextField(
    value = value,
    onValueChange = onChange,
    label = { Text(label, style = style(14, color = Muted)) },
    placeholder = { if (hint.isNotEmpty()) Text(hint, style = style(14, color = Faint)) },
    singleLine = true,
    textStyle = style(15),
    visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
    modifier = Modifier.fillMaxWidth(),
    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Glow, unfocusedBorderColor = Line, cursorColor = Glow),
  )
}

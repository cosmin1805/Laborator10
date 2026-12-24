package ro.pub.cs.systems.eim.lab10.siplinphone

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import org.linphone.core.*

class MainActivity : AppCompatActivity() {

    private val TAG = "EIM_SIP"

    private lateinit var core: Core

    private var started = false
    private var accountInUse: Account? = null
    private var registered = false
    private var busy = false
    private var activeCall: Call? = null

    private val micPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->

        Log.d(TAG, "Microphone permission granted: $granted")

        if (granted) {
            login()
        } else {
            notifyUser("Microphone permission required")
        }
    }

    private fun button(id: Int) = findViewById<Button>(id)

    private fun field(id: Int) = findViewById<EditText>(id)

    private fun notifyUser(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private val coreListener = object : CoreListenerStub() {

        // Exercise 6 - Registration state
        override fun onAccountRegistrationStateChanged(
            core: Core,
            account: Account,
            state: RegistrationState?,
            message: String
        ) {

            Log.d(
                TAG,
                "Registration state: $state | Message: $message | Same account: ${account == accountInUse}"
            )

            findViewById<TextView>(
                R.id.registration_status
            ).text = "$state - $message"

            when (state) {

                RegistrationState.Progress -> {
                    Log.d(TAG, "Registration in progress")

                    busy = true
                }

                RegistrationState.Ok -> {
                    Log.d(TAG, "Registration successful")

                    accountInUse = account
                    registered = true
                    busy = false

                    field(R.id.password).text.clear()

                    notifyUser("Registration successful")
                }

                RegistrationState.Failed -> {
                    Log.e(TAG, "Registration failed: $message")

                    registered = false
                    busy = false
                    accountInUse = null

                    notifyUser("Registration failed: $message")

                    window.decorView.post {
                        if (!isDestroyed && accountInUse == null) {
                            core.removeAccount(account)
                            core.clearAllAuthInfo()
                        }
                    }
                }

                RegistrationState.Cleared -> {
                    Log.d(TAG, "Registration cleared")

                    registered = false
                    busy = false
                    accountInUse = null

                    notifyUser("Unregistered")

                    window.decorView.post {
                        if (!isDestroyed && accountInUse == null) {
                            core.removeAccount(account)
                            core.clearAllAuthInfo()
                        }
                    }
                }

                else -> {
                    Log.d(TAG, "Other registration state: $state")
                }
            }

            updateUi()
        }

        // Exercise 8 - Call state
        override fun onCallStateChanged(
            core: Core,
            call: Call,
            state: Call.State?,
            message: String
        ) {

            Log.d(TAG, "Call state: $state | Message: $message")

            findViewById<TextView>(
                R.id.call_status
            ).text = "$state - $message"

            when (state) {

                Call.State.IncomingReceived -> {
                    activeCall = call

                    field(R.id.remote_address).setText(
                        call.remoteAddress.asStringUriOnly()
                    )

                    notifyUser("Incoming call")
                }

                Call.State.Connected -> {
                    activeCall = call

                    notifyUser("Call connected")
                }

                Call.State.StreamsRunning -> {
                    activeCall = call

                    Log.d(TAG, "Audio streams running")
                }

                Call.State.End,
                Call.State.Error,
                Call.State.Released -> {

                    Log.d(TAG, "Call finished: $message")

                    activeCall = null

                    core.setMicEnabled(true)

                    field(R.id.remote_address).text.clear()
                    field(R.id.dtmfedit).text.clear()
                }

                else -> {
                    activeCall = call
                }
            }

            updateUi()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContentView(R.layout.main_activity)

        Log.d(TAG, "MainActivity started")

        // Initialize Linphone
        val factory = Factory.instance()

        core = factory.createCore(null, null, this)

        core.setMaxCalls(1)

        core.addListener(coreListener)

        Log.d(TAG, "Linphone version: ${core.version}")
        Log.d(TAG, "Core listener attached")

        findViewById<TextView>(R.id.registration_status).text =
            "Linphone version: " + core.version

        field(R.id.password).isSaveEnabled = false

        // Exercise 5 - Register
        button(R.id.register).setOnClickListener {

            Log.d(TAG, "Register button pressed")

            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED
            ) {
                login()
            } else {
                micPermission.launch(Manifest.permission.RECORD_AUDIO)
            }
        }

        // Exercise 5 - Unregister
        button(R.id.unregister).setOnClickListener {

            Log.d(TAG, "Unregister button pressed")

            val account = accountInUse
                ?: return@setOnClickListener

            val params = account.params.clone()

            params.setRegisterEnabled(false)

            busy = true

            updateUi()

            val result = account.setParams(params)

            Log.d(TAG, "Unregister result: $result")

            if (result != 0) {
                busy = false

                updateUi()

                notifyUser("Could not unregister")
            }
        }

        // Exercise 7 - Outgoing call
        button(R.id.call).setOnClickListener {
            outgoingCall()
        }

        // Exercise 7 - Hang up
        button(R.id.hang_up).setOnClickListener {

            Log.d(TAG, "Hang up pressed")

            activeCall?.terminate()
        }

        // Exercise 8 - Answer
        button(R.id.answer).setOnClickListener {

            Log.d(TAG, "Answer pressed")

            if (activeCall?.accept() != 0) {
                notifyUser("Could not answer")
            }
        }

        // Toggle microphone
        button(R.id.mute_mic).setOnClickListener {

            core.setMicEnabled(!core.isMicEnabled())

            Log.d(TAG, "Microphone enabled: ${core.isMicEnabled()}")

            updateUi()
        }

        // Toggle speaker
        button(R.id.toggle_speaker).setOnClickListener {

            val call = activeCall
                ?: return@setOnClickListener

            val target =
                if (call.outputAudioDevice?.type == AudioDevice.Type.Speaker) {
                    AudioDevice.Type.Earpiece
                } else {
                    AudioDevice.Type.Speaker
                }

            val device = core.audioDevices.firstOrNull {
                it.type == target
            }

            if (device != null) {
                call.outputAudioDevice = device

                Log.d(TAG, "Audio device changed to $target")
            } else {
                notifyUser("Audio output unavailable")
            }
        }

        // Exercise 10 - DTMF
        button(R.id.dtmfsend).setOnClickListener {

            val tones = field(R.id.dtmfedit)
                .text.toString().trim()

            if (tones.isEmpty() || tones.any { it !in "0123456789*#" }) {

                notifyUser("Enter digits, * or #")

            } else if (activeCall?.sendDtmfs(tones) == 0) {

                field(R.id.dtmfedit).text.clear()

                Log.d(TAG, "DTMF sent successfully")

            } else {

                notifyUser("Could not send DTMF")
            }
        }

        updateUi()
    }

    // Exercise 5 - SIP authentication
    private fun login() {

        Log.d(TAG, "Login started")

        val username = field(R.id.username).text.toString().trim()
        val password = field(R.id.password).text.toString()
        val domain = field(R.id.domain).text.toString().trim()

        if (username.isBlank() ||
            '@' in username ||
            password.isEmpty() ||
            domain.isBlank()
        ) {
            notifyUser("Invalid credentials")

            Log.e(TAG, "Invalid input")

            return
        }

        val factory = Factory.instance()

        val identity = factory.createAddress(
            "sip:$username@$domain"
        ) ?: return notifyUser("Invalid SIP identity")

        val server = factory.createAddress(
            "sip:$domain"
        ) ?: return notifyUser("Invalid SIP domain")

        // Select transport protocol
        val transportType = when (
            findViewById<RadioGroup>(R.id.transport).checkedRadioButtonId
        ) {
            R.id.udp -> TransportType.Udp
            R.id.tcp -> TransportType.Tcp
            else -> TransportType.Tls
        }

        server.setTransport(transportType)

        Log.d(TAG, "Domain: $domain")
        Log.d(TAG, "Transport: $transportType")

        // Start Linphone engine
        if (!started) {

            Log.d(TAG, "Starting Linphone core")

            val startResult = core.start()

            Log.d(TAG, "Core start result: $startResult")

            if (startResult != 0) {
                notifyUser("Could not start Linphone")
                return
            }

            started = true
        }

        // Configure SIP account
        val params = core.createAccountParams()

        params.setIdentityAddress(identity)
        params.setServerAddress(server)
        params.setRegisterEnabled(true)

        val account = core.createAccount(params)

        val authInfo = factory.createAuthInfo(
            username,
            null,
            password,
            null,
            null,
            domain,
            null
        )

        accountInUse = account

        busy = true

        findViewById<TextView>(R.id.registration_status).text =
            "Registering..."

        updateUi()

        core.addAuthInfo(authInfo)

        Log.d(TAG, "Authentication information added")

        val result = core.addAccount(account)

        Log.d(TAG, "Add account result: $result")

        if (result == 0) {

            core.defaultAccount = account

            Log.d(TAG, "Default account configured")
            Log.d(TAG, "Current account state: ${account.state}")

        } else {

            Log.e(TAG, "Could not add SIP account")

            core.removeAuthInfo(authInfo)

            accountInUse = null
            busy = false

            updateUi()

            notifyUser("Could not add SIP account")
        }
    }

    // Exercise 7 - Initiate SIP call
    private fun outgoingCall() {

        val input = field(R.id.remote_address)
            .text.toString().trim()

        val target = input.removePrefix("sip:")

        if (target.substringBefore('@').isBlank() ||
            target.substringAfter('@', "").isBlank()
        ) {
            notifyUser("Enter user@domain")
            return
        }

        Log.d(TAG, "Starting outgoing call")

        val remoteAddress = Factory.instance().createAddress(
            "sip:$target"
        ) ?: return notifyUser("Invalid SIP address")

        val params = core.createCallParams(null)
            ?: return notifyUser("Could not create call parameters")

        // Allow RTP inspection during the laboratory test
        params.mediaEncryption = MediaEncryption.None

        val call = core.inviteAddressWithParams(
            remoteAddress,
            params
        ) ?: return notifyUser("Could not start call")

        activeCall = call

        updateUi()
    }

    // Update the user interface
    private fun updateUi() {

        val state = activeCall?.state

        val showCalls = registered || activeCall != null

        val idle = registered && !busy && activeCall == null

        val connected =
            state == Call.State.Connected ||
                    state == Call.State.StreamsRunning

        findViewById<View>(R.id.register_layout).visibility =
            if (showCalls) View.GONE else View.VISIBLE

        findViewById<View>(R.id.call_layout).visibility =
            if (showCalls) View.VISIBLE else View.GONE

        button(R.id.register).isEnabled = !busy && !showCalls

        button(R.id.unregister).isEnabled = idle

        button(R.id.call).isEnabled = idle

        field(R.id.remote_address).isEnabled = idle

        button(R.id.hang_up).isEnabled = activeCall != null

        button(R.id.answer).isEnabled =
            state == Call.State.IncomingReceived

        button(R.id.mute_mic).isEnabled = connected

        button(R.id.mute_mic).text =
            if (connected && !core.isMicEnabled()) {
                "Unmute"
            } else {
                "Mute"
            }

        button(R.id.toggle_speaker).isEnabled = connected

        button(R.id.dtmfsend).isEnabled =
            state == Call.State.StreamsRunning

        field(R.id.dtmfedit).isEnabled =
            state == Call.State.StreamsRunning
    }

    override fun onDestroy() {

        Log.d(TAG, "Stopping Linphone core")

        core.removeListener(coreListener)

        if (started) {
            core.stop()
        }

        super.onDestroy()
    }
}
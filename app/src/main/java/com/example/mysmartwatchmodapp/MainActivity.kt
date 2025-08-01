    package com.example.mysmartwatchmodapp
    
    import android.Manifest
    import android.bluetooth.*
    import android.bluetooth.le.*
    import android.content.Context
    import android.content.pm.PackageManager
    import android.os.*
    import android.util.Log
    import androidx.activity.ComponentActivity
    import androidx.activity.compose.setContent
    import androidx.activity.enableEdgeToEdge
    import androidx.compose.foundation.layout.*
    import androidx.compose.foundation.lazy.LazyColumn
    import androidx.compose.foundation.lazy.items
    import androidx.compose.material3.*
    import androidx.compose.runtime.*
    import androidx.compose.ui.Modifier
    import androidx.compose.ui.unit.dp
    import androidx.core.app.ActivityCompat
    import com.example.mysmartwatchmodapp.ui.theme.MySmartWatchModAppTheme
    import java.util.*
    
    class MainActivity : ComponentActivity() {
    
        private lateinit var bluetoothAdapter: BluetoothAdapter
        private lateinit var bleScanner: BluetoothLeScanner
        private var bluetoothGatt: BluetoothGatt? = null
        private var writableCharacteristic: BluetoothGattCharacteristic? = null
    
        private val WATCH_NAME = "URB FITX" //watch name , shown when your watch is open for bt connection
        private val SERVICE_UUID = UUID.fromString("0000f618-0000-1000-8000-00805f9b34fb")
        private val CHAR_UUID = UUID.fromString("0000b002-0000-1000-8000-00805f9b34fb")
    
        private var scanCallback: ScanCallback? = null
    
        private val handler = Handler(Looper.getMainLooper())
    
        private var isConnecting = false
    
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            enableEdgeToEdge()
    
            val bluetoothManager = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
            bluetoothAdapter = bluetoothManager.adapter
            bleScanner = bluetoothAdapter.bluetoothLeScanner
    
            requestPermissions()
    
            setContent {
                MySmartWatchModAppTheme {
                    var status by remember { mutableStateOf("Status: Waiting for permissions...") }
                    val discoveredDevices = remember { mutableStateListOf<Pair<String, String>>() }
    
                    LaunchedEffect(Unit) {
                        if (hasPermissions()) {
                            status = "Status: Scanning for devices..."
                            startBleScan(discoveredDevices, onStatusUpdate = { msg ->
                                status = msg
                                Log.d("BLE", msg)
                            })
                        } else {
                            status = "Status: Permissions not granted"
                        }
                    }
    
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp)
                    ) {
                        Text(text = status)
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(text = "Nearby BLE Devices:")
                        LazyColumn {
                            items(discoveredDevices) { (name, address) ->
                                Text(text = "$name\n$address", modifier = Modifier.padding(8.dp))
                            }
                        }
                    }
                }
            }
        }
    
        private fun hasPermissions(): Boolean {
            return ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED &&
                    ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED &&
                    ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        }
    
        private fun requestPermissions() {
            val permissions = arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.ACCESS_FINE_LOCATION
            )
            ActivityCompat.requestPermissions(this, permissions, 1)
        }
    
        override fun onRequestPermissionsResult(
            requestCode: Int, permissions: Array<out String>, grantResults: IntArray
        ) {
            super.onRequestPermissionsResult(requestCode, permissions, grantResults)
            if (requestCode == 1 && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
                // Permissions granted - restart app or scan again if needed
                Log.d("BLE", "Permissions granted, restart app or scan again.")
            } else {
                Log.d("BLE", "Permissions denied.")
            }
        }

    
        private fun startBleScan(
            discoveredDevices: MutableList<Pair<String, String>>,
            onStatusUpdate: (String) -> Unit
        ) {
            // Clear old devices
            discoveredDevices.clear()
    
            scanCallback = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult) {
                    val device = result.device
                    val name = device.name ?: "Unknown"
                    val address = device.address
                    val entry = name to address
    
                    if (!discoveredDevices.contains(entry)) {
                        discoveredDevices.add(entry)
                        onStatusUpdate("Found device: $name ($address)")
                    }
    
                    if (name == WATCH_NAME && !isConnecting) {
                        isConnecting = true
                        onStatusUpdate("Target device found, connecting to $name...")
                        bleScanner.stopScan(this)
                        connectToDevice(device, onStatusUpdate)
                    }
                }
    
                override fun onScanFailed(errorCode: Int) {
                    onStatusUpdate("Scan failed with error: $errorCode")
                }
            }
    
            bleScanner.startScan(
                listOf(ScanFilter.Builder().build()),
                ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),
                scanCallback
            )
    
            // Stop scanning after 15 seconds
            handler.postDelayed({
                scanCallback?.let { bleScanner.stopScan(it) }
                onStatusUpdate("Scan stopped.")
            }, 15000)
        }
    
        private fun connectToDevice(device: BluetoothDevice, onStatusUpdate: (String) -> Unit) {
            bluetoothGatt = device.connectGatt(this, false, object : BluetoothGattCallback() {
    
                override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                    super.onConnectionStateChange(gatt, status, newState)
                    if (newState == BluetoothProfile.STATE_CONNECTED) {
                        onStatusUpdate("Connected to ${gatt.device.name}")
                        Log.d("BLE", "Connected to ${gatt.device.name}")
                        bluetoothGatt = gatt
                        gatt.requestMtu(517)
                       // handler.postDelayed({ gatt.discoverServices() }, 1000)
                    } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                        onStatusUpdate("Disconnected from ${gatt.device.name}")
                        Log.d("BLE", "Disconnected from ${gatt.device.name}")
                        isConnecting = false
                        writableCharacteristic = null
                    }
                }
                override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
                    super.onMtuChanged(gatt, mtu, status)
                    Log.d("BLE", "MTU changed to $mtu with status $status")
                    if (status == BluetoothGatt.GATT_SUCCESS) {
                        // Now discover services AFTER MTU is successfully negotiated
                        handler.postDelayed({ gatt.discoverServices() }, 500)
                    }
                }
                override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                    super.onServicesDiscovered(gatt, status)
                    if (status == BluetoothGatt.GATT_SUCCESS) {
                        val service = gatt.getService(SERVICE_UUID)
                        Log.d("BLE", "Services discovered:")
                        for (service in gatt.services) {
                            Log.d("BLE", "Service UUID: ${service.uuid}")
                            for (characteristic in service.characteristics) {
                                Log.d("BLE", " - Characteristic UUID: ${characteristic.uuid}")
                            }
                        }
                        if (service != null) {
    
                            writableCharacteristic = service.getCharacteristic(CHAR_UUID)
    
                            if (writableCharacteristic != null) {
                                val ch=writableCharacteristic
                                val props = ch?.properties
                                Log.d("BLE", "Characteristic properties: $props")
    
                                val canWrite = (props ?: 0).and(BluetoothGattCharacteristic.PROPERTY_WRITE) != 0
                                val canWriteNoResponse = (props ?: 0).and(BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
    
    
                                if (canWrite || canWriteNoResponse) {
                                    //writableCharacteristic = characteristic
                                    Log.d("BLE", "Writable characteristic set.")
                                } else {
                                    Log.d("BLE", "Characteristic exists but is not writable.")
                                }
                                // Wait 5 seconds then send message
                                handler.postDelayed({

                                    repeat(5) { attempt ->
                                        handler.postDelayed({
                                            //Add your hex decimal code here fetched from bluetooth snoop log using wire shark
                                            //Remember to change the Device CHAR_UUID, SERVICE_UUID and WATCH_NAME
                                            sendFullPayloadOnce(
                                                "",
                                                onStatusUpdate
                                            )

                                        }, attempt * 150L)
                                    }
    
                                }, 5000)
    
                            } else {
                                onStatusUpdate("Writable characteristic NOT found.")
                                Log.d("BLE", "Writable characteristic NOT found.")
                            }
                        } else {
                            onStatusUpdate("Service NOT found.")
                            Log.d("BLE", "Service NOT found.")
                        }
                    } else {
                        onStatusUpdate("Service discovery failed with status $status")
                        Log.d("BLE", "Service discovery failed with status $status")
                    }
                }
    
                override fun onCharacteristicWrite(
                    gatt: BluetoothGatt,
                    characteristic: BluetoothGattCharacteristic,
                    status: Int
                ) {
                    super.onCharacteristicWrite(gatt, characteristic, status)
                    if (status == BluetoothGatt.GATT_SUCCESS) {
                        onStatusUpdate("Message sent successfully")
                        Log.d("BLE", "Message sent successfully")
                    } else {
                        onStatusUpdate("Failed to send message with status $status")
                        Log.d("BLE", "Failed to send message with status $status")
                    }
                }
            })
        }
    
        private fun sendMessage(message: String, onStatusUpdate: (String) -> Unit) {
            val gatt = bluetoothGatt
            val characteristic = writableCharacteristic
    
            if (gatt == null || characteristic == null) {
                onStatusUpdate("No GATT connection or writable characteristic. Cannot send message.")
                Log.d("BLE", "No GATT connection or writable characteristic.")
                return
            }
    
            characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            characteristic.value = message.toByteArray(Charsets.UTF_8)
    
            val success = gatt.writeCharacteristic(characteristic)
            if (success) {
                onStatusUpdate("Sending message: $message")
                Log.d("BLE", "Sending message: $message")
            } else {
                onStatusUpdate("Failed to initiate message write")
                Log.d("BLE", "Failed to initiate message write")
            }
        }
    
        private fun sendHexCommand(hexString: String, onStatusUpdate: (String) -> Unit) {
            val gatt = bluetoothGatt
            val characteristic = writableCharacteristic
    
            if (gatt == null || characteristic == null) {
                onStatusUpdate("No GATT connection or writable characteristic. Cannot send command.")
                Log.d("BLE", "No GATT connection or writable characteristic.")
                return
            }
    
            // Convert hex string to byte array
            val commandBytes = hexString.chunked(2)
                .map { it.toInt(16).toByte() }
                .toByteArray()
    
            characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            characteristic.value = commandBytes
    
            val success = gatt.writeCharacteristic(characteristic)
            if (success) {
                onStatusUpdate("Sending command: $hexString")
                Log.d("BLE", "Sending command: $hexString")
            } else {
                onStatusUpdate("Failed to initiate command write")
                Log.d("BLE", "Failed to initiate command write")
            }
        }
    
        private fun sendLongHexCommand(fullHex: String, onStatusUpdate: (String) -> Unit) {
            val gatt = bluetoothGatt
            val characteristic = writableCharacteristic
    
            if (gatt == null || characteristic == null) {
                onStatusUpdate("No GATT connection or writable characteristic. Cannot send command.")
                return
            }
    
            val hexChunks = fullHex.chunked(40) // 40 hex chars = 20 bytes
            sendChunkSequentially(gatt, characteristic, hexChunks, 0, onStatusUpdate)
        }
    
        private fun sendChunkSequentially(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            chunks: List<String>,
            index: Int,
            onStatusUpdate: (String) -> Unit
        ) {
            if (index >= chunks.size) {
                onStatusUpdate("All chunks sent.")
                return
            }
    
            val chunk = chunks[index]
            val byteArray = chunk.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    
            characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            characteristic.value = byteArray
    
            val success = gatt.writeCharacteristic(characteristic)
            if (success) {
                onStatusUpdate("Sent chunk ${index + 1}/${chunks.size}: $chunk")
                Log.d("BLE", "Chunk $index sent: $chunk")
            } else {
                onStatusUpdate("Failed to send chunk $index")
                Log.e("BLE", "Failed to send chunk $index: $chunk")
                return
            }
    
            handler.postDelayed({
                sendChunkSequentially(gatt, characteristic, chunks, index + 1, onStatusUpdate)
            }, 100) // Wait 100ms between chunks
        }
    

    


        fun sendFullPayloadOnce(hexString: String, onStatusUpdate: (String) -> Unit) {
            val gatt = bluetoothGatt
            val characteristic = writableCharacteristic ?: return

            // Convert hex string to mutable byte array
            val byteArray = hexString.chunked(2).map { it.toInt(16).toByte() }.toMutableList()

            // Ensure the array is long enough to patch length at index 3–4
            if (byteArray.size < 5) {
                onStatusUpdate("Invalid hex string. Too short.")
                return
            }

            // Calculate actual payload size (total length - header bytes [0-4])
            val payloadLength = byteArray.size - 5

            // Patch the correct length into byteArray[3] (LSB) and byteArray[4] (MSB)
            byteArray[3] = (payloadLength and 0xFF).toByte()         // LSB
            byteArray[4] = ((payloadLength shr 8) and 0xFF).toByte() // MSB

            // Now send it
            characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            characteristic.value = byteArray.toByteArray()

            val success = gatt?.writeCharacteristic(characteristic) ?: false
            if (success) {
                onStatusUpdate("Payload sent: ${byteArray.size} bytes (length: $payloadLength)")
            } else {
                onStatusUpdate("Failed to send payload.")
            }
        }

    }

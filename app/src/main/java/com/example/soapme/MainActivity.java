package com.example.soapme;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;
import android.app.Notification;
import android.app.NotificationManager;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class MainActivity extends AppCompatActivity {

    private static final int PERMISSION_REQUEST_CODE = 101;
    private static final String TAG = "BluetoothTracker";
    private static final long SCAN_PERIOD = 10000; // Stops scanning after 10 seconds

    private BluetoothAdapter bluetoothAdapter;
    private BluetoothLeScanner bluetoothLeScanner;
    private BluetoothGatt bluetoothGatt;
    private TextView statusTextView;
    private TextView dataTextView;
    private Button connectButton;
    private Button disconnectButton;
    private Button resetButton;
    private boolean isScanning = false;
    private boolean isConnected = false;
    private final Handler handler = new Handler(Looper.getMainLooper());

    // Required UUIDs matched with Arduino sketch
    private static final UUID SERVICE_UUID = UUID.fromString("4A910001-B5A3-F393-E0A9-E50E24DCCA9E");
    private static final UUID CHARACTERISTIC_UUID = UUID.fromString("4A910002-B5A3-F393-E0A9-E50E24DCCA9E");
    private static final UUID CONFIG_CHARACTERISTIC_UUID = UUID.fromString("4A910003-B5A3-F393-E0A9-E50E24DCCA9E");
    private static final UUID CLIENT_CHARACTERISTIC_CONFIG_UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    private final ScanCallback leScanCallback = new ScanCallback() {
        @Override
        public void onScanResult(int callbackType, ScanResult result) {
            super.onScanResult(callbackType, result);
            BluetoothDevice device = result.getDevice();
            if (device != null) {
                try {
                    String name = device.getName();
                    String address = device.getAddress();
                    Log.d(TAG, "Discovered BLE device: " + name + " [" + address + "]");
                    if (name != null && name.contains("SoapTracker")) {
                        Log.d(TAG, "Target BLE device found! Connecting...");
                        stopScanning();
                        connectToDevice(device);
                    }
                } catch (SecurityException e) {
                    Log.e(TAG, "Permission missing during scan result processing", e);
                }
            }
        }

        @Override
        public void onBatchScanResults(List<ScanResult> results) {
            super.onBatchScanResults(results);
        }

        @Override
        public void onScanFailed(int errorCode) {
            super.onScanFailed(errorCode);
            Log.e(TAG, "BLE Scan Failed with code: " + errorCode);
            runOnUiThread(() -> statusTextView.setText("Scan failed. Code: " + errorCode));
        }
    };

    private final BluetoothGattCallback gattCallback = new BluetoothGattCallback() {
        @Override
        public void onConnectionStateChange(BluetoothGatt gatt, int status, int newState) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    Log.i(TAG, "Connected to GATT server. Attempting to discover services...");
                    runOnUiThread(() -> statusTextView.setText("Connected! Negotiating MTU..."));
                    try {
                        if (!gatt.requestMtu(64)) {
                            gatt.discoverServices();
                        }
                    } catch (SecurityException e) {
                        Log.e(TAG, "Security exception when discovering services", e);
                    }
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    Log.i(TAG, "Disconnected from GATT server.");
                    isConnected = false;
                    runOnUiThread(() -> {
                        statusTextView.setText("Disconnected!");
                        setUiConnected(false);
                    });
                    closeGatt();
                }
            } else {
                Log.e(TAG, "GATT Connection failed with status code: " + status);
                isConnected = false;
                runOnUiThread(() -> {
                    statusTextView.setText("Connection failed. Error Code: " + status);
                    setUiConnected(false);
                });
                closeGatt();
            }
        }

        @Override
        public void onMtuChanged(BluetoothGatt gatt, int mtu, int status) {
            Log.i(TAG, "MTU changed to " + mtu);
            try {
                gatt.discoverServices();
            } catch (SecurityException e) {
                Log.e(TAG, "Security exception when discovering services", e);
            }
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt gatt, int status) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                BluetoothGattService service = gatt.getService(SERVICE_UUID);
                if (service != null) {
                    BluetoothGattCharacteristic characteristic = service.getCharacteristic(CHARACTERISTIC_UUID);
                    if (characteristic != null) {
                        try {
                            gatt.setCharacteristicNotification(characteristic, true);
                            android.bluetooth.BluetoothGattDescriptor descriptor = characteristic.getDescriptor(CLIENT_CHARACTERISTIC_CONFIG_UUID);
                            if (descriptor != null) {
                                descriptor.setValue(android.bluetooth.BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                                gatt.writeDescriptor(descriptor);
                                isConnected = true;
                                runOnUiThread(() -> {
                                    statusTextView.setText("Connected to device.\nReceiving dynamic updates...");
                                    setUiConnected(true);
                                });
                            }
                        } catch (SecurityException e) {
                            Log.e(TAG, "Permission error enabling notifications", e);
                        }
                    } else {
                        Log.e(TAG, "Required characteristic not found on target device");
                    }
                } else {
                    Log.e(TAG, "Required service not found on target device");
                }
            } else {
                Log.e(TAG, "onServicesDiscovered received error: " + status);
            }
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic) {
            if (CHARACTERISTIC_UUID.equals(characteristic.getUuid())) {
                byte[] dataBytes = characteristic.getValue();
                String receivedString = new String(dataBytes);
                Log.d(TAG, "Data updated from device: " + receivedString);
                parseAndHandleNotification(receivedString);
            }
        }

        @Override
        public void onCharacteristicRead(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic, int status) {
            if (status == BluetoothGatt.GATT_SUCCESS && CHARACTERISTIC_UUID.equals(characteristic.getUuid())) {
                byte[] dataBytes = characteristic.getValue();
                String receivedString = new String(dataBytes);
                Log.d(TAG, "Data read from device: " + receivedString);
                parseAndHandleNotification(receivedString);
            }
        }
    };

    private boolean isLowSoapNotificationActive = false;

    private void parseAndHandleNotification(String payload) {
        if (payload == null || payload.trim().isEmpty()) return;
        try {
            String[] parts = payload.trim().split(",");
            if (parts.length >= 6) {
                int totalPumps = Integer.parseInt(parts[0].trim());
                int pumpsRemaining = Integer.parseInt(parts[1].trim());
                float percentRemaining = Float.parseFloat(parts[3].trim());
                float fluidRemainingOz = Float.parseFloat(parts[4].trim());
                boolean lowSoapAlert = "1".equals(parts[5].trim());

                // Display total pumps to the user clearly
                runOnUiThread(() -> dataTextView.setText(String.valueOf(totalPumps)));

                if (lowSoapAlert) {
                    boolean alertUser = !isLowSoapNotificationActive;
                    isLowSoapNotificationActive = true;
                    LowSoapNotificationHelper.showOrUpdateNotification(
                            this, percentRemaining, fluidRemainingOz, totalPumps, pumpsRemaining, alertUser);
                } else {
                    isLowSoapNotificationActive = false;
                    LowSoapNotificationHelper.dismiss(this);
                }
            }
        } catch (NumberFormatException e) {
            Log.e(TAG, "Error parsing payload for notification: " + payload, e);
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_main);
        LowSoapNotificationHelper.createNotificationChannel(this);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        statusTextView = findViewById(R.id.statusTextView);
        dataTextView = findViewById(R.id.dataTextView);
        connectButton = findViewById(R.id.connectbutton);
        disconnectButton = findViewById(R.id.disconnectbutton);
        resetButton = findViewById(R.id.resetbutton);
        resetButton.setEnabled(false);
        disconnectButton.setEnabled(false);

        BluetoothManager bluetoothManager = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        if (bluetoothManager != null) {
            bluetoothAdapter = bluetoothManager.getAdapter();
            if (bluetoothAdapter != null) {
                bluetoothLeScanner = bluetoothAdapter.getBluetoothLeScanner();
            }
        }

        connectButton.setOnClickListener(v -> {
            if (hasRequiredPermissions()) {
                if (isLocationServiceEnabled()) {
                    startScanning();
                } else {
                    Toast.makeText(this, "Please enable Location Services to scan for BLE devices.", Toast.LENGTH_LONG).show();
                    Intent intent = new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS);
                    startActivity(intent);
                }
            } else {
                requestRequiredPermissions();
            }
        });

        disconnectButton.setOnClickListener(v -> {
            disconnectDevice();
        });

        resetButton.setOnClickListener(v -> {
            sendResetCommand();
        });
    }

    private void disconnectDevice() {
        stopScanning();
        if (bluetoothGatt != null) {
            try {
                bluetoothGatt.disconnect();
            } catch (SecurityException e) {
                Log.e(TAG, "Security exception when disconnecting", e);
            }
        }
        isConnected = false;
        closeGatt();
        statusTextView.setText("Disconnected");
        dataTextView.setText("0.00");
        setUiConnected(false);
    }

    private void setUiConnected(boolean connected) {
        connectButton.setEnabled(!connected);
        disconnectButton.setEnabled(connected);
        resetButton.setEnabled(connected);
    }

    private boolean isLocationServiceEnabled() {
        LocationManager locationManager = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        if (locationManager != null) {
            return locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                    locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
        }
        return false;
    }

    private void sendResetCommand() {
        if (bluetoothGatt == null) return;
        BluetoothGattService service = bluetoothGatt.getService(SERVICE_UUID);
        if (service != null) {
            BluetoothGattCharacteristic configChar = service.getCharacteristic(CONFIG_CHARACTERISTIC_UUID);
            if (configChar != null) {
                try {
                    configChar.setValue("RESET");
                    bluetoothGatt.writeCharacteristic(configChar);
                    Log.i(TAG, "Sent RESET command to device.");
                    Toast.makeText(this, "Reset command sent!", Toast.LENGTH_SHORT).show();
                } catch (SecurityException e) {
                    Log.e(TAG, "Permission error writing config characteristic", e);
                }
            } else {
                Log.e(TAG, "Config characteristic not found for writing RESET");
            }
        } else {
            Log.e(TAG, "Service not found for writing RESET");
        }
    }

    private void startScanning() {
        if (isScanning || bluetoothLeScanner == null) return;

        handler.postDelayed(this::stopScanning, SCAN_PERIOD);

        isScanning = true;
        try {
            bluetoothLeScanner.startScan(leScanCallback);
            statusTextView.setText("Scanning...");
        } catch (SecurityException e) {
            Log.e(TAG, "Security exception when starting BLE scan", e);
            statusTextView.setText("Permission denied");
        }
    }

    private void stopScanning() {
        if (!isScanning || bluetoothLeScanner == null) return;

        isScanning = false;
        try {
            bluetoothLeScanner.stopScan(leScanCallback);
            if (statusTextView.getText().toString().equals("Scanning...")) {
                statusTextView.setText("Scan stopped.");
            }
        } catch (SecurityException e) {
            Log.e(TAG, "Security exception when stopping BLE scan", e);
        }
    }

    private void connectToDevice(BluetoothDevice device) {
        closeGatt();
        try {
            bluetoothGatt = device.connectGatt(this, false, gattCallback);
            statusTextView.setText("Connecting...");
        } catch (SecurityException e) {
            Log.e(TAG, "Security exception when connecting to device", e);
        }
    }

    private void closeGatt() {
        if (bluetoothGatt == null) return;
        try {
            bluetoothGatt.close();
        } catch (SecurityException e) {
            Log.e(TAG, "Security exception when closing GATT client", e);
        }
        bluetoothGatt = null;
    }

    private boolean hasRequiredPermissions() {
        boolean hasBluetooth = false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            hasBluetooth = ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED &&
                    ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
        } else {
            hasBluetooth = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        }
        boolean hasNotification = true;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            hasNotification = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        }
        return hasBluetooth && hasNotification;
    }

    private void requestRequiredPermissions() {
        List<String> listPermissionsNeeded = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listPermissionsNeeded.add(Manifest.permission.BLUETOOTH_SCAN);
            listPermissionsNeeded.add(Manifest.permission.BLUETOOTH_CONNECT);
        } else {
            listPermissionsNeeded.add(Manifest.permission.ACCESS_FINE_LOCATION);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            listPermissionsNeeded.add(Manifest.permission.POST_NOTIFICATIONS);
        }

        ActivityCompat.requestPermissions(this,
                listPermissionsNeeded.toArray(new String[0]),
                PERMISSION_REQUEST_CODE);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == PERMISSION_REQUEST_CODE) {
            boolean allGranted = true;
            for (int result : grantResults) {
                if (result != PackageManager.PERMISSION_GRANTED) {
                    allGranted = false;
                    break;
                }
            }
            if (allGranted) {
                if (isLocationServiceEnabled()) {
                    startScanning();
                } else {
                    Toast.makeText(this, "Please enable Location Services to scan for BLE devices.", Toast.LENGTH_LONG).show();
                    Intent intent = new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS);
                    startActivity(intent);
                }
            } else {
                Toast.makeText(this, "Bluetooth scan permissions are required to discover devices.", Toast.LENGTH_SHORT).show();
            }
        }
    }

    @Override
    protected void onDestroy() {
        stopScanning();
        closeGatt();
        super.onDestroy();
    }
}
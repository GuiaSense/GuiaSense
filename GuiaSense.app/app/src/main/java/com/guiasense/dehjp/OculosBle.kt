package com.guiasense.dehjp

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * Conexão Bluetooth (BLE) direta com o óculos: entrega o alerta ao app mesmo SEM
 * internet. Procura o óculos pelo serviço GuiaSense, conecta, liga as notificações e,
 * se a conexão cair, volta a procurar sozinho. Os callbacks chegam na thread principal.
 */
@SuppressLint("MissingPermission") // as permissões são conferidas em temPermissoes()
class OculosBle(
    private val context: Context,
    private val aoReceber: (ProtocoloBle.Pacote) -> Unit,
    private val aoMudarConexao: (Boolean) -> Unit,
) {
    companion object {
        private const val TAG = "OculosBle"
        private const val ESPERA_NOVA_BUSCA_MS = 3_000L

        /** Permissões de Bluetooth que o app precisa pedir nesta versão do Android. */
        fun permissoesNecessarias(): Array<String> =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
            else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

        fun temPermissoes(context: Context) = permissoesNecessarias().all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
    }

    private val principal = Handler(Looper.getMainLooper())
    private val adaptador = context.getSystemService(BluetoothManager::class.java)?.adapter
    private var gatt: BluetoothGatt? = null
    private var buscando = false
    private var ativo = false

    var conectado = false
        private set

    fun iniciar() {
        if (ativo) return
        ativo = true
        buscar()
    }

    fun parar() {
        ativo = false
        principal.removeCallbacksAndMessages(null)
        pararBusca()
        gatt?.close()
        gatt = null
        mudarConexao(false)
    }

    private fun buscar() {
        if (!ativo || buscando || gatt != null) return
        val scanner = adaptador?.bluetoothLeScanner
        if (!temPermissoes(context) || adaptador?.isEnabled != true || scanner == null) {
            Log.w(TAG, "Bluetooth indisponível (desligado ou sem permissão); nova tentativa em breve")
            principal.postDelayed({ buscar() }, ESPERA_NOVA_BUSCA_MS * 3)
            return
        }
        val filtro = ScanFilter.Builder().setServiceUuid(ParcelUuid(ProtocoloBle.SERVICO)).build()
        val ajustes = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        buscando = true
        scanner.startScan(listOf(filtro), ajustes, aoAchar)
        Log.i(TAG, "Procurando o óculos por Bluetooth…")
    }

    private fun pararBusca() {
        if (!buscando) return
        buscando = false
        try { adaptador?.bluetoothLeScanner?.stopScan(aoAchar) } catch (_: Exception) { }
    }

    private val aoAchar = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            principal.post { conectar(result.device) }
        }
        override fun onScanFailed(errorCode: Int) {
            Log.w(TAG, "Busca falhou ($errorCode)")
            buscando = false
            principal.postDelayed({ buscar() }, ESPERA_NOVA_BUSCA_MS)
        }
    }

    private fun conectar(dispositivo: BluetoothDevice) {
        if (!ativo || gatt != null) return
        pararBusca()
        Log.i(TAG, "Óculos encontrado: conectando")
        gatt = dispositivo.connectGatt(context, false, retorno, BluetoothDevice.TRANSPORT_LE)
    }

    private fun desconectouTentarDeNovo() {
        gatt?.close()
        gatt = null
        mudarConexao(false)
        if (ativo) principal.postDelayed({ buscar() }, ESPERA_NOVA_BUSCA_MS)
    }

    private fun mudarConexao(novo: Boolean) {
        if (conectado == novo) return
        conectado = novo
        aoMudarConexao(novo)
    }

    private val retorno = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, novoEstado: Int) {
            principal.post {
                if (novoEstado == BluetoothProfile.STATE_CONNECTED) g.discoverServices()
                else desconectouTentarDeNovo()
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            principal.post {
                val ch = g.getService(ProtocoloBle.SERVICO)?.getCharacteristic(ProtocoloBle.ESTADO)
                if (ch == null) { g.disconnect(); return@post }
                g.setCharacteristicNotification(ch, true)
                val cccd = ch.getDescriptor(ProtocoloBle.CCCD)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    g.writeDescriptor(cccd, android.bluetooth.BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                } else {
                    @Suppress("DEPRECATION")
                    cccd.value = android.bluetooth.BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    @Suppress("DEPRECATION")
                    g.writeDescriptor(cccd)
                }
                mudarConexao(true)
                Log.i(TAG, "Conectado ao óculos por Bluetooth")
            }
        }

        // Android 13+
        override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic, valor: ByteArray) {
            entregar(valor)
        }

        // Android 12 e anteriores
        @Deprecated("Usado só até o Android 12")
        override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                @Suppress("DEPRECATION")
                entregar(ch.value)
            }
        }
    }

    private fun entregar(valor: ByteArray?) {
        val pacote = ProtocoloBle.decodificar(valor) ?: return
        principal.post { aoReceber(pacote) }
    }
}

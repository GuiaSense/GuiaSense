package com.guiasense.dehjp

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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
        private const val LIMITE_ESCRITA_MS = 3_000L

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

    /** true depois que as notificações foram ligadas: o BLE só aceita uma operação por vez. */
    private var pronto = false
    private var escritaPendente: ((Boolean) -> Unit)? = null
    private val escritaDemorou = Runnable { terminarEscrita(false) }

    var conectado = false
        private set

    /**
     * Bluetooth do celular desligado ou religado. O Android nem sempre avisa que a conexão
     * caiu nesse caso: sem isto o app ficaria preso a uma conexão morta, sem procurar o
     * óculos de novo (e sem alertas), mesmo com o Bluetooth religado.
     */
    private val aoMudarBluetooth = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                BluetoothAdapter.STATE_TURNING_OFF, BluetoothAdapter.STATE_OFF -> {
                    Log.i(TAG, "Bluetooth do celular desligado")
                    pararBusca()
                    soltarConexao()
                }
                BluetoothAdapter.STATE_ON -> buscar()
            }
        }
    }

    fun iniciar() {
        if (ativo) return
        ativo = true
        ContextCompat.registerReceiver(context, aoMudarBluetooth,
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED), ContextCompat.RECEIVER_EXPORTED)
        buscar()
    }

    fun parar() {
        if (ativo) context.unregisterReceiver(aoMudarBluetooth)
        ativo = false
        principal.removeCallbacksAndMessages(null)
        pararBusca()
        soltarConexao()
    }

    private fun soltarConexao() {
        try { gatt?.close() } catch (e: Exception) { Log.w(TAG, "Conexão já estava encerrada", e) }
        gatt = null
        pronto = false
        terminarEscrita(false)
        mudarConexao(false)
    }

    /** Grava o alcance no óculos. [aoTerminar] é chamado uma vez, na thread principal. */
    fun enviarAlcance(alcanceM: Double, aoTerminar: (Boolean) -> Unit) {
        val g = gatt
        // Firmware antigo não tem esta característica: quem chamou usa o Firebase.
        val ch = g?.getService(ProtocoloBle.SERVICO)?.getCharacteristic(ProtocoloBle.ALCANCE)
        if (g == null || ch == null || !pronto || escritaPendente != null) { aoTerminar(false); return }
        escritaPendente = aoTerminar
        val valor = ProtocoloBle.codificarAlcance(alcanceM)
        val aceito = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                g.writeCharacteristic(ch, valor, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                ch.value = valor
                @Suppress("DEPRECATION")
                g.writeCharacteristic(ch)
            }
        } catch (e: RuntimeException) {  // o Bluetooth caiu neste instante (DeadObjectException)
            Log.w(TAG, "Conexão caiu ao enviar o alcance", e)
            false
        }
        if (aceito) principal.postDelayed(escritaDemorou, LIMITE_ESCRITA_MS) else terminarEscrita(false)
    }

    private fun terminarEscrita(ok: Boolean) {
        principal.removeCallbacks(escritaDemorou)
        val retornoEscrita = escritaPendente ?: return
        escritaPendente = null
        retornoEscrita(ok)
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
        try {
            scanner.startScan(listOf(filtro), ajustes, aoAchar)
        } catch (e: RuntimeException) {  // o Bluetooth foi desligado neste instante
            Log.w(TAG, "Busca não iniciou; nova tentativa em breve", e)
            principal.postDelayed({ buscar() }, ESPERA_NOVA_BUSCA_MS)
            return
        }
        buscando = true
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
        soltarConexao()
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
                if (g !== gatt) return@post  // aviso atrasado de uma conexão já encerrada
                if (novoEstado == BluetoothProfile.STATE_CONNECTED) g.discoverServices()
                else desconectouTentarDeNovo()
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            principal.post {
                if (g !== gatt) return@post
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

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            principal.post { if (g === gatt) pronto = true }
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, ch: BluetoothGattCharacteristic, status: Int) {
            principal.post { if (g === gatt) terminarEscrita(status == BluetoothGatt.GATT_SUCCESS) }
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

package cn.aibandu

import android.annotation.TargetApi
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.TetheringManager
import android.os.Build
import android.os.IBinder
import cn.aibandu.data.Store
import cn.aibandu.mcp.BanduLanAddress
import cn.aibandu.mcp.BanduMcpHttp
import cn.aibandu.mcp.BanduMcpIdentity
import cn.aibandu.mcp.BanduMcpProtocol
import cn.aibandu.mcp.BanduMcpTools
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.SocketException
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit

class BanduMcpService : Service() {
    internal enum class Status { OFF, STARTING, NO_NETWORK, AVAILABLE, ERROR }
    internal data class State(
        val status: Status = Status.OFF,
        val url: String = "",
        val certificate: String = "",
        val lastUse: Long = 0,
        val hotspot: Boolean = false,
        val fingerprint: String = ""
    ) {
        val desktopAddress: String get() = if(url.isEmpty()) "" else "$url#$fingerprint"
    }

    private val worker=Executors.newSingleThreadScheduledExecutor()
    private val connectivity by lazy {getSystemService(ConnectivityManager::class.java)}
    private var registered=false
    private var unregisterTethering: (()->Unit)?=null
    private var tetheredWifi=emptySet<String>()
    private var server: BanduMcpHttp?=null
    private var boundAddress: BanduLanAddress?=null
    private val networks=linkedMapOf<Network,LinkProperties>()
    private val wifiCallback=object : ConnectivityManager.NetworkCallback() {
        override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) {
            submit {
                networks[network]=properties
                bind()
            }
        }

        override fun onLost(network: Network) {
            submit {
                networks.remove(network)
                bind()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?,flags: Int,startId: Int): Int {
        if(intent?.action==STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if(active===this)return START_NOT_STICKY
        val manager=getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL,"连接电脑",NotificationManager.IMPORTANCE_LOW))
        startForeground(NOTIFICATION,notification())
        synchronized(lock) {
            active=this
            state=State(Status.STARTING)
        }
        try {
            val wifi=NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
            connectivity.registerNetworkCallback(wifi,wifiCallback)
            registered=true
            if(Build.VERSION.SDK_INT>=36)unregisterTethering=watchTethering(this,::submit) { names ->
                tetheredWifi=names
                bind()
            }
            // The Wi-Fi network callback doesn't report an access point's downstream link.
            worker.scheduleWithFixedDelay({ if(active===this)bind() },0,3,TimeUnit.SECONDS)
        } catch(_:RuntimeException) {
            publish(State(Status.ERROR))
        }
        return START_NOT_STICKY
    }

    private fun bind() {
        val wifi=networks.values.mapNotNull { properties ->
            properties.interfaceName?.let { it to properties.linkAddresses.mapNotNull { link -> link.address as? Inet4Address } }
        }.toMap()
        val local=try {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().filter { it.isUp }
                .associate { it.name to it.inetAddresses.toList().filterIsInstance<Inet4Address>() }
        } catch(_:SocketException) {
            emptyMap()
        }
        val address=BanduLanAddress.choose(wifi,local,tetheredWifi,boundAddress)
        if(address==boundAddress && server!=null)return
        closeServer()
        if(address==null) {
            publish(State(Status.NO_NETWORK))
            return
        }
        publish(State(Status.STARTING))
        try {
            val ca=BanduMcpIdentity.authority(applicationContext)
            check(BanduMcpIdentity.password(applicationContext)!=null)
            val tools=BanduMcpTools(Store.get(applicationContext))
            val protocol=BanduMcpProtocol(tools::call) {
                synchronized(lock) {
                    if(active===this && state.status==Status.AVAILABLE)state=state.copy(lastUse=System.currentTimeMillis())
                }
            }
            val listener=BanduMcpHttp(address.ip,PORT,BanduMcpIdentity.serverTls(ca,address.ip),
                {if(active===this)BanduMcpIdentity.password(applicationContext) else null},protocol)
            server=listener
            listener.start(5000,true)
            boundAddress=address
            publish(State(Status.AVAILABLE,"https://${address.ip.hostAddress}:$PORT/mcp",ca.certificatePem(),
                hotspot=address.hotspot,fingerprint=BanduMcpIdentity.fingerprint(ca)))
        } catch(_:Exception) {
            closeServer()
            publish(State(Status.ERROR))
        }
    }

    private fun closeServer() {
        server?.stop()
        server=null
        boundAddress=null
    }

    private fun submit(action: ()->Unit) {
        try {
            worker.execute { if(active===this)action() }
        } catch(_:RejectedExecutionException) {
            // The service has stopped and a network callback was already queued.
        }
    }

    private fun publish(value: State) {
        synchronized(lock) { if(active===this)state=value }
    }

    private fun notification(): Notification {
        val stop=PendingIntent.getService(this,1,Intent(this,BanduMcpService::class.java).setAction(STOP),PendingIntent.FLAG_IMMUTABLE)
        val open=PendingIntent.getActivity(this,2,Intent(this,MainActivity::class.java).setAction(OPEN)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this,CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_share)
            .setContentTitle("电脑伴读服务已开启")
            .setContentText("通过局域网连接手机书架")
            .setContentIntent(open)
            .setOngoing(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .addAction(Notification.Action.Builder(null,"停止",stop).build())
            .build()
    }

    override fun onDestroy() {
        if(registered)connectivity.unregisterNetworkCallback(wifiCallback)
        unregisterTethering?.invoke()
        synchronized(lock) {
            if(active===this) {
                active=null
                state=State()
            }
        }
        worker.execute {closeServer()}
        worker.shutdown()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    companion object {
        internal const val OPEN="cn.aibandu.OPEN_MCP_SETTINGS"
        private const val STOP="cn.aibandu.STOP_MCP"
        internal const val CHANNEL="bandu_mcp"
        private const val NOTIFICATION=72
        private const val PORT=8765
        private val lock=Any()
        @Volatile private var active: BanduMcpService?=null
        @Volatile internal var state=State()
            private set

        internal fun start(context: Context) {
            context.startForegroundService(Intent(context,BanduMcpService::class.java))
        }

        internal fun stop(context: Context) {
            context.stopService(Intent(context,BanduMcpService::class.java))
        }
    }
}

@TargetApi(36)
private fun watchTethering(context: Context,submit: (()->Unit)->Unit,onChange: (Set<String>)->Unit): (()->Unit)? {
    val manager=context.getSystemService(TetheringManager::class.java)?:return null
    val callback=object : TetheringManager.TetheringEventCallback {
        override fun onTetheredInterfacesChanged(interfaces: Set<android.net.TetheringInterface>) {
            onChange(interfaces.filter { it.type==TetheringManager.TETHERING_WIFI }.map { it.`interface` }.toSet())
        }
    }
    try {
        manager.registerTetheringEventCallback({ action -> submit { action.run() } },callback)
    } catch(_:RuntimeException) {
        return null
    }
    return { runCatching { manager.unregisterTetheringEventCallback(callback) } }
}

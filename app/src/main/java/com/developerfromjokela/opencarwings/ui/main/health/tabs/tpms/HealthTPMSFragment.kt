package com.developerfromjokela.opencarwings.ui.main.health.tabs.tpms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.developerfromjokela.opencarwings.MainActivity
import com.developerfromjokela.opencarwings.OpenCARWINGS
import com.developerfromjokela.opencarwings.R
import com.developerfromjokela.opencarwings.ui.elements.Leaf3DPose
import com.developerfromjokela.opencarwings.ui.main.Vehicle3DModel
import com.developerfromjokela.opencarwings.ui.main.resolveVehicle3DModel
import com.developerfromjokela.opencarwings.utils.LocaleUnitUtils
import com.developerfromjokela.opencarwings.websocket.WSClient
import com.developerfromjokela.opencarwings.websocket.WSClientEvent
import org.openapitools.client.models.Car
import org.openapitools.client.models.VehicleHealthInfo
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle


class HealthTPMSFragment : Fragment() {

    private var serverReceiver: BroadcastReceiver? = null

    private var healthInfo: VehicleHealthInfo? = null
    private var color: String = ""
    private var isZe1: Boolean = false
    private var modelAsset: String? = null
    private val carColorState = mutableStateOf("")
    private val modelAssetState = mutableStateOf<String?>(null)

    private lateinit var tpmsFR: TextView
    private lateinit var tpmsFL: TextView
    private lateinit var tpmsRR: TextView
    private lateinit var tpmsRL: TextView
    private lateinit var mileage: TextView
    private lateinit var maintenanceAlert: TextView
    private lateinit var lastUpdated: TextView

    private lateinit var tpmsLight: ImageView
    private lateinit var carOverlay: ImageView
    private lateinit var carOverlayCompose: ComposeView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        arguments?.let {
            healthInfo =
                it.getString(ARG_HEALTHINFO)
                    ?.let { it1 -> WSClient.moshi.adapter(VehicleHealthInfo::class.java).fromJson(it1) }
            color = it.getString(ARG_COLOR, "")
            isZe1 = if (it.containsKey(ARG_IS_ZE1)) {
                it.getBoolean(ARG_IS_ZE1, false)
            } else {
                color.lowercase().startsWith("l2_")
            }
            modelAsset = when {
                it.containsKey(ARG_MODEL_ASSET) -> it.getString(ARG_MODEL_ASSET)
                isZe1 -> Vehicle3DModel.ZE1.assetPath
                color.lowercase().startsWith("l_") -> Vehicle3DModel.ZE0.assetPath
                else -> null
            }
        }
        carColorState.value = color
        modelAssetState.value = modelAsset
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        val view = inflater.inflate(R.layout.fragment_health_tpms, container, false)

        tpmsFR = view.findViewById(R.id.tpmsFR)
        tpmsFL = view.findViewById(R.id.tpmsFL)
        tpmsRR = view.findViewById(R.id.tpmsRR)
        tpmsRL = view.findViewById(R.id.tpmsRL)
        mileage = view.findViewById(R.id.mileage)
        maintenanceAlert = view.findViewById(R.id.maintenanceAlert)
        lastUpdated = view.findViewById(R.id.tpmsLastUpdated)
        tpmsLight = view.findViewById(R.id.tpmsWarnIcon)
        carOverlay = view.findViewById(R.id.carOverlay)
        carOverlayCompose = view.findViewById(R.id.carOverlayCompose)
        carOverlayCompose.setOnTouchListener { _, _ -> true }
        return view
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        updateUIState()
    }

    private fun updateUIState() {
        val (valFR, unitFR) = LocaleUnitUtils.convertTirePressure(healthInfo?.tpmsFrFloat?.toDouble() ?: healthInfo?.tpmsFr?.toDouble() ?: 0.0)
        val (valFL, unitFL) = LocaleUnitUtils.convertTirePressure(healthInfo?.tpmsFlFloat?.toDouble() ?: healthInfo?.tpmsFl?.toDouble() ?: 0.0)
        val (valRR, unitRR) = LocaleUnitUtils.convertTirePressure(healthInfo?.tpmsRrFloat?.toDouble() ?: healthInfo?.tpmsRr?.toDouble() ?: 0.0)
        val (valRL, unitRL) = LocaleUnitUtils.convertTirePressure(healthInfo?.tpmsRlFloat?.toDouble() ?: healthInfo?.tpmsRl?.toDouble() ?: 0.0)
        tpmsFR.text = resources.getString(R.string.tpmsReading, if(valFR == 0.0) "--" else pressureFormatter.format(valFR), unitFR)
        tpmsFL.text = resources.getString(R.string.tpmsReading, if(valFL == 0.0) "--" else pressureFormatter.format(valFL), unitFL)
        tpmsRR.text = resources.getString(R.string.tpmsReading, if(valRR == 0.0) "--" else pressureFormatter.format(valRR), unitRR)
        tpmsRL.text = resources.getString(R.string.tpmsReading, if(valRL == 0.0) "--" else pressureFormatter.format(valRL), unitRL)

        val (milValue, milUnit) = LocaleUnitUtils.convertDistance(healthInfo?.mileage?.toDouble() ?: 0.0)
        mileage.text = resources.getString(R.string.maintenanceMileage, (healthInfo?.mileage?.let { "${milValue.toInt()} $milUnit" } ?: "--"))
        maintenanceAlert.text = resources.getString(R.string.maintenanceAlert, (if (healthInfo?.maintenanceAlert == true) getString(R.string.yes) else getString(R.string.no)))

        lastUpdated.text = healthInfo?.lastUpdated?.atZoneSameInstant(ZoneId.systemDefault())
            ?.toLocalDateTime()?.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT))
            ?: "---"

        tpmsLight.visibility = if (healthInfo?.tpmsLight == true) View.VISIBLE else View.INVISIBLE
        carColorState.value = color
        modelAssetState.value = modelAsset
        if (modelAsset != null) {
            carOverlayCompose.visibility = View.VISIBLE
            // Keep INVISIBLE (not GONE) so ConstraintLayout chains/anchors to carOverlay stay intact
            carOverlay.visibility = View.INVISIBLE
        } else {
            carOverlayCompose.visibility = View.GONE
            carOverlay.visibility = View.VISIBLE
            val carImageResId = when (color) {
                "l_coulisred" -> R.drawable.o_l_coulisred
                "l_deepblue" -> R.drawable.o_l_deepblue
                "l_forgedbronze" -> R.drawable.o_l_forgedbronze
                "l_gunmetallic" -> R.drawable.o_l_gunmetallic
                "l_pearlwhite" -> R.drawable.o_l_pearlwhite
                "l_planetblue" -> R.drawable.o_l_planetblue
                "l_superblack" -> R.drawable.o_l_superblack
                "l2_pearlwhite" -> R.drawable.o_l2_pearlwhite
                "l2_gunmetallic" -> R.drawable.o_l2_gunmetallic
                "l2_jadefrostmetallic" -> R.drawable.o_l2_jadefrostmetallic
                "l2_superblack" -> R.drawable.o_l2_superblack
                "l2_vividblue" -> R.drawable.o_l2_vividblue
                "env200_white" -> R.drawable.o_env200_white
                else -> null
            }

            carImageResId?.let { carOverlay.setImageResource(it) }
        }
        attachCar()
    }

    private fun attachCar() {
        val asset = modelAsset ?: return
        val host = (requireActivity() as MainActivity).leaf3DHost
        host.carState = host.carState.copy(
            modelAssetPath = asset,
            carColor = color
        )
        val slot = carOverlayCompose.parent as? ViewGroup ?: return
        slot.isClickable = false
        slot.isFocusable = false
        slot.setOnTouchListener { _, _ ->  true}
        host.claim(slot, "tpms", Leaf3DPose.TopDown)
        carOverlayCompose.visibility = View.GONE
    }

    override fun onResume() {
        super.onResume()
        attachCar()
        serverReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.hasExtra("type")) {
                    try {
                        when (intent.getStringExtra("type")) {
                            "carInfo" -> {
                                intent.getStringExtra("car")?.let { alertStr ->
                                    WSClient.moshi.adapter(Car::class.java)
                                        .fromJson(
                                            alertStr
                                        )?.let {
                                            WSClientEvent.UpdatedCarInfo(
                                                it
                                            )
                                        }
                                }?.let {
                                    healthInfo = it.car.vehHealth
                                    color = it.car.color?.value ?: ""
                                    val resolved = resolveVehicle3DModel(it.car)
                                    isZe1 = resolved == Vehicle3DModel.ZE1
                                    modelAsset = resolved.assetPath
                                    updateUIState()
                                }
                            }
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }
            }
        }
        context?.let {
            ContextCompat.registerReceiver(
                it,
                serverReceiver,
                IntentFilter(OpenCARWINGS.WS_BROADCAST),
                ContextCompat.RECEIVER_EXPORTED
            )
        }
    }

    override fun onPause() {
        super.onPause()
        serverReceiver?.let {
            context?.unregisterReceiver(it)
            serverReceiver = null
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        serverReceiver?.let {
            context?.unregisterReceiver(it)
            serverReceiver = null
        }
    }

    companion object {
        const val ARG_HEALTHINFO = "healthinfo"
        const val ARG_COLOR = "color"
        const val ARG_IS_ZE1 = "is_ze1"
        const val ARG_MODEL_ASSET = "model_asset"

        private val pressureFormatter =
            DecimalFormat("0.##", DecimalFormatSymbols.getInstance())

        @JvmStatic
        fun newInstance(
            healthInfo: VehicleHealthInfo?,
            color: String,
            isZe1: Boolean = color.lowercase().startsWith("l2_"),
            modelAsset: String? = if (isZe1) Vehicle3DModel.ZE1.assetPath else if (color.lowercase().startsWith("l_")) Vehicle3DModel.ZE0.assetPath else null
        ) =
            HealthTPMSFragment().apply {
                arguments = Bundle().apply {
                    healthInfo?.let {
                        putString(ARG_HEALTHINFO, WSClient.moshi.adapter(VehicleHealthInfo::class.java).toJson(it))
                    }
                    putString(ARG_COLOR, color)
                    putBoolean(ARG_IS_ZE1, isZe1)
                    putString(ARG_MODEL_ASSET, modelAsset)
                }
            }
    }
}
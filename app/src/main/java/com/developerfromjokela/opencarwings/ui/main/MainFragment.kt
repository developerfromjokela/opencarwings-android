package com.developerfromjokela.opencarwings.ui.main

import android.content.BroadcastReceiver
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.AnimationDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.text.Html
import android.util.Log
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.AdapterView.OnItemSelectedListener
import android.widget.ArrayAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.Spinner
import android.widget.TextView
import androidx.annotation.ColorInt
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.core.view.MenuHost
import androidx.core.view.MenuProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.NavOptions
import androidx.navigation.Navigation
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.developerfromjokela.opencarwings.BuildConfig
import com.developerfromjokela.opencarwings.MainActivity
import com.developerfromjokela.opencarwings.OpenCARWINGS
import com.developerfromjokela.opencarwings.R
import com.developerfromjokela.opencarwings.databinding.FragmentMainBinding
import com.developerfromjokela.opencarwings.ui.elements.Leaf3DCarState
import com.developerfromjokela.opencarwings.ui.elements.Leaf3DPose
import com.developerfromjokela.opencarwings.ui.elements.resolveTurnSignalPatternForAlert
import com.developerfromjokela.opencarwings.ui.elements.quickactions.adapters.QuickActionsAdapter
import com.developerfromjokela.opencarwings.ui.main.evinfo.EVInfoFragment.Companion.ARG_EVINFO
import com.developerfromjokela.opencarwings.ui.main.health.HealthFragment.Companion.ARG_COLOR
import com.developerfromjokela.opencarwings.ui.main.health.HealthFragment.Companion.ARG_HEALTHINFO
import com.developerfromjokela.opencarwings.ui.main.health.HealthFragment.Companion.ARG_IS_ZE1
import com.developerfromjokela.opencarwings.ui.main.health.HealthFragment.Companion.ARG_MODEL_ASSET
import com.developerfromjokela.opencarwings.ui.main.location.LocationFragment.Companion.ARG_LOCATIONINFO
import com.developerfromjokela.opencarwings.ui.main.notifications.NotificationsFragment.Companion.ARG_NOTIFICATIONS
import com.developerfromjokela.opencarwings.ui.main.notifications.NotificationsListWrapper
import com.developerfromjokela.opencarwings.ui.main.tcusettings.TCUSettingsFragment.Companion.ARG_TCUCONFIG
import com.developerfromjokela.opencarwings.ui.main.tcusettings.TCUSettingsFragment.Companion.ARG_TCUCONFIG_REFRESHING
import com.developerfromjokela.opencarwings.ui.main.timers.TimersFragment.Companion.ARG_TIMERS
import com.developerfromjokela.opencarwings.ui.main.timers.TimersListWrapper
import com.developerfromjokela.opencarwings.ui.utils.CommandPinBottomSheetFragment
import com.developerfromjokela.opencarwings.ui.utils.SetupPinBottomSheetFragment
import com.developerfromjokela.opencarwings.utils.PreferencesHelper
import com.developerfromjokela.opencarwings.websocket.WSClient
import com.developerfromjokela.opencarwings.websocket.WSClientEvent
import com.google.android.flexbox.FlexDirection
import com.google.android.flexbox.FlexboxLayoutManager
import com.google.android.flexbox.JustifyContent
import com.google.android.gms.tasks.OnCompleteListener
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.google.firebase.messaging.FirebaseMessaging
import org.openapitools.client.models.AlertHistory
import org.openapitools.client.models.AlertHistoryFull
import org.openapitools.client.models.Car
import org.openapitools.client.models.CarSerializerList
import org.openapitools.client.models.EVInfo
import org.openapitools.client.models.LocationInfo
import org.openapitools.client.models.TCUConfiguration
import org.openapitools.client.models.VehicleHealthInfo
import java.text.DecimalFormat

class MainFragment : Fragment() {

    private lateinit var viewModel: MainViewModel
    private var _binding: FragmentMainBinding? = null

    private var serverReceiver: BroadcastReceiver? = null

    // This property is only valid between onCreateView and
    // onDestroyView.
    private val binding get() = _binding!!

    private var topMargin = 0

    private var scrollToTopOnReturn = false

    companion object {
        private val tempDecimal = DecimalFormat("0.##")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewModel =  ViewModelProvider.create(
            this,
            factory = MainViewModel.Factory
        )[MainViewModel::class]
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentMainBinding.inflate(inflater, container, false)
        return binding.root
    }

    private fun dpToPx(dp: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        dp.toFloat(),
        resources.displayMetrics
    ).toInt()

    private fun applyCarRenderFrameLayout(isZE1: Boolean) {
        val frameLp = binding.carStatusRenderFrame.layoutParams as? ViewGroup.MarginLayoutParams
        val targetHeightPx = dpToPx(if (isZE1) 200 else 150)
        val targetFrameTopPx = dpToPx(if (isZE1) 2 else 32)
        if (frameLp != null && (frameLp.height != targetHeightPx || frameLp.topMargin != targetFrameTopPx)) {
            frameLp.height = targetHeightPx
            frameLp.topMargin = targetFrameTopPx
            binding.carStatusRenderFrame.layoutParams = frameLp
        }
        val targetAcTopPx = dpToPx(if (isZE1) 4 else 16)
        listOf(binding.iconRangeAcOn, binding.iconRangeAcOff).forEach { icon ->
            val iconLp = icon.layoutParams as? ViewGroup.MarginLayoutParams
            if (iconLp != null && iconLp.topMargin != targetAcTopPx) {
                iconLp.topMargin = targetAcTopPx
                icon.layoutParams = iconLp
            }
        }
        binding.carComposeView.visibility = View.GONE
        binding.carStatusImage.visibility = if (isZE1) View.GONE else View.VISIBLE
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)


        val menuHost: MenuHost = requireActivity()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ViewCompat.setOnApplyWindowInsetsListener(requireActivity().findViewById<View>(android.R.id.content)) { _, insets ->
                val safeInsets = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                topMargin = safeInsets.top
                insets
            }
        }
        menuHost.addMenuProvider(object : MenuProvider {
            override fun onCreateMenu(menu: Menu, menuInflater: MenuInflater) {
                menuInflater.inflate(R.menu.main_menu, menu)
            }

            override fun onMenuItemSelected(menuItem: android.view.MenuItem): Boolean {
                when(menuItem.itemId) {
                    R.id.app_settings -> {
                        showSettingsDialog()
                    }
                }
                return true
            }
        }, viewLifecycleOwner)

        val preferenceHelper = PreferencesHelper(requireContext())
        if (preferenceHelper.whatsNew != BuildConfig.VERSION_CODE.toString()) {
            preferenceHelper.whatsNew = BuildConfig.VERSION_CODE.toString()
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.whats_new)
                .setMessage(Html.fromHtml(getString(R.string.whats_new_content)))
                .setPositiveButton(R.string.close, object : DialogInterface.OnClickListener {
                    override fun onClick(p0: DialogInterface?, p1: Int) {
                        p0?.dismiss()
                    }
                }).show()
        }

        var spinner2 = (requireActivity() as MainActivity).findViewById<Spinner>(R.id.spinner_toolbar)
        val carArrayAdapter = NavAdapter(requireContext(), viewModel.uiState.value?.cars?.map { CarPickerItem(it) } ?: emptyList())

        // Setup RecyclerView
        binding.menuItems.layoutManager = LinearLayoutManager(context)
        binding.menuItems.adapter = HomeTabsAdapter(context, emptyList()) // Implement MenuAdapter
        (binding.menuItems.adapter as HomeTabsAdapter).setClickListener(object :
            HomeTabsAdapter.ItemClickListener {
            override fun onItemClick(view: View?, position: Int) {
                val item = (binding.menuItems.adapter as HomeTabsAdapter).mData[position]
                if (item.id == 1) {
                    findNavController().navigate(R.id.action_mainFragment_to_EVInfoFragment, Bundle().apply {
                        putString(ARG_EVINFO, WSClient.moshi.adapter(EVInfo::class.java).toJson(viewModel.uiState.value?.car?.evInfo))
                    })
                }
                if (item.id == 2) {
                    findNavController().navigate(R.id.action_mainFragment_to_locationFragment, Bundle().apply {
                        putString(ARG_LOCATIONINFO, WSClient.moshi.adapter(LocationInfo::class.java).toJson(viewModel.uiState.value?.car?.location))
                    })
                }
                if (item.id == 3) {
                    findNavController().navigate(R.id.action_mainFragment_to_notificationsFragment, Bundle().apply {
                        putString(ARG_NOTIFICATIONS, WSClient.moshi.adapter(NotificationsListWrapper::class.java).toJson(
                            NotificationsListWrapper(viewModel.notificationsState.value ?: emptyList())))
                    })
                }
                if (item.id == 4) {
                    findNavController().navigate(R.id.action_mainFragment_to_TCUSettingsFragment, Bundle().apply {
                        putString(ARG_TCUCONFIG, WSClient.moshi.adapter(TCUConfiguration::class.java).toJson(viewModel.uiState.value?.car?.tcuConfiguration))
                        putBoolean(ARG_TCUCONFIG_REFRESHING, viewModel.uiState.value?.isCommandExecuting ?: false)
                    })
                }
                if (item.id == 5) {
                    findNavController().navigate(R.id.action_mainFragment_to_timersFragment, Bundle().apply {
                        putString(ARG_TIMERS, WSClient.moshi.adapter(TimersListWrapper::class.java).toJson(
                            TimersListWrapper(viewModel.uiState.value?.car?.timerCommands ?: emptyList())))
                    })
                }
                if (item.id == 6) {
                    scrollToTopOnReturn = true
                    findNavController().navigate(R.id.action_mainFragment_to_HealthFragment, Bundle().apply {
                        val currentCar = viewModel.uiState.value?.car
                        val model3d = currentCar?.let { resolveVehicle3DModel(it) } ?: Vehicle3DModel.NONE
                        putString(ARG_HEALTHINFO, WSClient.moshi.adapter(VehicleHealthInfo::class.java).toJson(currentCar?.vehHealth))
                        putString(ARG_COLOR, currentCar?.color?.value)
                        putBoolean(ARG_IS_ZE1, model3d == Vehicle3DModel.ZE1)
                        putString(ARG_MODEL_ASSET, model3d.assetPath)
                    })
                }
            }
        })

        // Swipe to refresh
        binding.swipeRefreshHome.setOnRefreshListener {
            viewModel.onRefresh()
        }

        // Quick actions

        val quickActionsRecyclerView = binding.quickActonBar
        val quickActionsManager = FlexboxLayoutManager(requireContext())
        var quickActionsAdapter = QuickActionsAdapter(context, { _ -> })
        quickActionsManager.flexDirection = FlexDirection.ROW
        quickActionsManager.justifyContent = JustifyContent.SPACE_EVENLY
        quickActionsRecyclerView.layoutManager = quickActionsManager
        quickActionsRecyclerView.adapter = quickActionsAdapter

        childFragmentManager.setFragmentResultListener(
            CommandPinBottomSheetFragment.REQUEST_KEY, viewLifecycleOwner
        ) { _, bundle ->
            val pinCode = bundle.getString(CommandPinBottomSheetFragment.BUNDLE_PIN)
            if (!pinCode.isNullOrBlank()) {
                viewModel.pinEntered(pinCode)
            }
        }


        childFragmentManager.setFragmentResultListener(
            SetupPinBottomSheetFragment.REQUEST_KEY, viewLifecycleOwner
        ) { _, bundle ->
            val pinCode = bundle.getString(CommandPinBottomSheetFragment.BUNDLE_PIN)
            if (!pinCode.isNullOrBlank()) {
                viewModel.pinSetupComplete(pinCode)
            }
        }

        // Observe UI state
        viewModel.uiState.observe(viewLifecycleOwner) { state ->
            if (state.forceLogout) {
                val navBuilder = NavOptions.Builder()
                val navOptions: NavOptions = navBuilder.setPopUpTo(R.id.loginFragment, false).build()
                Navigation.findNavController(view).navigate(R.id.loginFragment, null, navOptions)
                return@observe
            }

            if (state.showPinPrompt) {
                if (childFragmentManager.findFragmentByTag(CommandPinBottomSheetFragment.TAG) == null) {
                    CommandPinBottomSheetFragment().show(childFragmentManager, CommandPinBottomSheetFragment.TAG)
                }
            }

            if (state.showSetupPinPrompt) {
                if (childFragmentManager.findFragmentByTag(SetupPinBottomSheetFragment.TAG) == null) {
                    SetupPinBottomSheetFragment.newInstance(otpRequired = viewModel.accountInfoState.value?.is2faEnabled == true).show(childFragmentManager,
                        SetupPinBottomSheetFragment.TAG)
                }
            }

            if (state.sendSmsToNumber != null) {
                val uri = ("smsto:" + state.sendSmsToNumber).toUri()
                val it = Intent(Intent.ACTION_SENDTO, uri)
                it.putExtra("sms_body", getString(R.string.telematics_sms));
                startActivity(it)
                viewModel.smsSendingComplete()
            }

            if (spinner2 == null) {
                spinner2 = (requireActivity() as MainActivity).findViewById(R.id.spinner_toolbar)
                spinner2.onItemSelectedListener = object : OnItemSelectedListener {
                    override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                        val selectedCarData = carArrayAdapter.getItem(position)?.car
                        if (selectedCarData != null && selectedCarData.vin != preferenceHelper.activeCarVin) {
                            preferenceHelper.activeCarVin = selectedCarData.vin
                            viewModel.onCarChange()
                        }
                    }

                    override fun onNothingSelected(p0: AdapterView<*>?) {

                    }
                }
            }

            carArrayAdapter.clear()
            state.cars.forEach { carArrayAdapter.add(CarPickerItem(it)) }
            carArrayAdapter.notifyDataSetChanged()
            if (spinner2 != null)
                spinner2.adapter = carArrayAdapter

            if (state.car != null) {
                spinner2.setSelection(state.cars.indexOfFirst { cD -> cD.vin == preferenceHelper.activeCarVin  })
            }

            binding.swipeRefreshHome.isEnabled = !state.isCommandExecuting && state.car?.supportedCommands?.contains(1) == true
            binding.mainContent.visibility = if (state.isFirstTimeLoading) View.INVISIBLE else View.VISIBLE
            binding.initialLoadingProgress.visibility = if (state.isFirstTimeLoading) View.VISIBLE else View.GONE
            binding.swipeRefreshHome.isRefreshing = state.isRefreshing
            binding.carUpdatingProgress.visibility = if (state.isLoading || state.isCommandExecuting) View.VISIBLE else View.GONE
            binding.battPercent.text = state.batteryPercent
            binding.carStatus.text = state.carStatus
            var layers = emptyList<Drawable>()

            val use3D = state.car?.let { resolveVehicle3DModel(it).assetPath } != null
            applyCarRenderFrameLayout(use3D)

            val host = (requireActivity() as MainActivity).leaf3DHost
            val modelAsset = state.car?.let { resolveVehicle3DModel(it).assetPath }
            if (modelAsset != null && state.car != null) {
                val socPercent = (state.car.evInfo.socDisplay ?: state.car.evInfo.soc)?.toFloat()
                    ?: ((state.activeSegments / 12f) * 100f)
                val isChargeTimerActive = state.car.timerCommands.any {
                    it.enabled == true && it.commandType == 2
                }
                host.carState = Leaf3DCarState(
                    modelAssetPath = modelAsset,
                    carColor = state.car.color?.value,
                    isPluggedIn = state.isPluggedIn,
                    isCharging = state.isCharging,
                    isQuickCharging = state.isQuickCharging,
                    isChargingInterrupted = state.isChargingInterrupted,
                    isMoving = state.carGear != 0,
                    isReverse = state.carGear == 2,
                    isHeadlightsOn = state.isRunning,
                    batterySocPercent = socPercent,
                    isClimateOn = state.isAcOn && !state.isRunning,
                    isChargeTimerActive = isChargeTimerActive
                )
                host.claim(binding.carStatusRenderFrame, "home", Leaf3DPose.Status, interactive = true)
            } else if (host.owner == "home") {
                host.release()
            }

            if (!use3D) {

                state.carImageResId?.let {
                    ContextCompat.getDrawable(requireContext(), it)?.let {
                        layers += it
                    }
                }

                if (state.isRunning) {
                    ContextCompat.getDrawable(requireContext(), R.drawable.l_hd)?.let {
                        layers += it
                    }
                }

                if (state.isPluggedIn || state.isQuickCharging) {
                    ContextCompat.getDrawable(requireContext(), R.drawable.l_cp)?.let {
                        layers += it
                    }
                    if (!state.isCharging && !state.isQuickCharging) {
                        ContextCompat.getDrawable(requireContext(), R.drawable.l_cw)?.let {
                            layers += it
                        }
                    }
                }

                if (state.isChargingInterrupted && !state.isQuickCharging) {
                    ContextCompat.getDrawable(requireContext(), R.drawable.l_ci)?.let {
                        layers += it
                    }
                }

                if (state.isCharging && !state.isQuickCharging) {
                    ContextCompat.getDrawable(requireContext(), R.drawable.l_chg)?.let {
                        layers += it
                    }
                }

                if (state.isCharging && state.isQuickCharging) {
                    ContextCompat.getDrawable(requireContext(), R.drawable.l_q_chg)?.let {
                        layers += it
                    }
                }

                if (state.carGear != 0) {
                    var animId = R.drawable.l_tireanim;
                    if (state.car?.color?.value?.startsWith("env200") == true)
                        animId = R.drawable.env200_tireanim
                    val anim =
                        ContextCompat.getDrawable(requireContext(), animId) as AnimationDrawable
                    layers += anim
                    anim.start()
                }

                binding.carStatusImage.setImageDrawable(
                    if (layers.isNotEmpty()) LayerDrawable(layers.toTypedArray()) else null
                )
            }
            binding.sharedAccessInfo.visibility = if (state.sharedAccess == null) {View.GONE} else {View.VISIBLE}
            binding.sharedAccessInfo.text = if (state.sharedAccess?.accessEnd != null) {
                getString(R.string.shared_access_with_duration, state.sharedAccessEnds)
            } else {
                getString(R.string.shared_access)
            }
            binding.rangeAcOn.text = state.rangeAcOn
            binding.rangeAcOff.text = state.rangeAcOff
            binding.leafSegment.setActiveSegments(state.activeSegments)
            binding.leafSegment.setCharging(state.isCharging, state.isQuickCharging)
            binding.carModel.text = state.carModel
            binding.carInformation.text = state.vin
            binding.tcuId.text = "TCU ID: ${state.tcuId}"
            binding.naviId.text = "Navi ID: ${state.naviId}"
            binding.tcuSoft.text = getString(R.string.tcu_software, state.tcuSoftware)
            binding.cabinTemp.visibility = if (state.cabinTemp != null) View.VISIBLE else View.GONE
            if (state.cabinTemp != null) {
                val tmpVal = if (state.cabinTemp.first >= 87.5 || state.cabinTemp.first <= -40)  "--" else tempDecimal.format(state.cabinTemp.first)
                binding.cabinTemp.text = getString(R.string.cabin_temp, tmpVal, state.cabinTemp.second)
            }
            binding.battSoh.text = "SOH: ${state.soh}"
            binding.capBars.text = getString(R.string.capacity_bars, state.capacityBars)
            binding.battPackCap.text = getString(R.string.battery_cap, state.batteryCapacity)
            binding.odometer.text = state.odometer
            binding.lastUpdatedDate.text = getString(R.string.last_updated_format, state.lastUpdated)
            binding.mainOperatorName.text = state.carrier
            binding.mainSignal.setImageResource(state.signalDrawable ?: R.drawable.signal_0)
            (binding.menuItems.adapter as HomeTabsAdapter).updateItems(state.menuItems)
            (binding.quickActonBar.adapter as QuickActionsAdapter).setCarData(state.car)
            (binding.quickActonBar.adapter as QuickActionsAdapter).updateItems(state.quickActions)
            state.genericError?.let {
                context?.let {ctx ->
                    val builder = MaterialAlertDialogBuilder(ctx)
                        .setTitle(it)
                        .setMessage(state.error)
                        .setCancelable(!state.fatalError)
                        .setPositiveButton(R.string.close) {dlg, _ ->
                            dlg.dismiss()
                            if (state.fatalError) {
                                requireActivity().finish()
                            }
                        }
                    if (state.fatalError) {
                        builder.setNegativeButton(R.string.sign_out) {dlg, _ ->
                            dlg.dismiss()
                            performSignOut()
                        }
                    }
                    builder.show()
                }
            }
        }

        FirebaseMessaging.getInstance().token.addOnCompleteListener(OnCompleteListener { task ->
            if (!task.isSuccessful) {
                Log.w("MF", "Fetching FCM registration token failed", task.exception)
                return@OnCompleteListener
            }
            // Get new FCM registration token
            val token = task.result
            viewModel.updateTokenMeta(token)
        })
    }

    private fun getColorFromAttr(attrId: Int): Int {
        return try {
            context?.resources?.getColor(attrId, requireContext().theme) ?: 0
        } catch (ignored: java.lang.Exception) {
            val typedValue = TypedValue()
            val theme = requireContext().theme
            theme.resolveAttribute(attrId, typedValue, true)
            @ColorInt val color = typedValue.data
            color
        }
    }

    private fun onServerEvent(event: WSClientEvent?) {
        event?.let {
            when (it) {
                is WSClientEvent.Connected -> {
                    Log.d("MainActivity", "Connected, silent: ${it.silent}")
                    if (viewModel.firstSocketConnection.value == false) {
                        viewModel.firstSocketConnection.value = true
                    } else {
                        viewModel.refreshCurrentCarInfo()
                    }
                    if (!it.silent) {
                        showTopSnackAlert(getString(R.string.connected))
                    } else {}
                }
                is WSClientEvent.Disconnected -> Log.d("MainActivity", "Disconnected")
                is WSClientEvent.Reconnecting -> {
                    Log.d("MainActivity", "Reconnecting")
                    showTopSnackAlert(getString(R.string.reconnecting))
                }
                is WSClientEvent.ClientError -> {
                    Log.e("MainActivity", "Error: ${it.error}")
                    context?.let { ctx ->
                        MaterialAlertDialogBuilder(ctx)
                            .setTitle(R.string.internal_app_error)
                            .setMessage(it.error)
                            .setPositiveButton(R.string.close) {dlg, _ ->
                                dlg.dismiss()
                            }
                            .show()
                    }
                }
                is WSClientEvent.Alert -> {
                    val activeCar = viewModel.uiState.value?.car
                    val isActiveCarAlert = activeCar != null && (
                        (it.alert.car?.id != null && it.alert.car.id == activeCar.id) ||
                        (it.alert.car?.vin != null && it.alert.car.vin == activeCar.vin)
                    )
                    val list: MutableList<AlertHistory> = viewModel.notificationsState.value?.toMutableList() ?: mutableListOf()
                    if (it.alert.car?.id == viewModel.uiState.value?.car?.id) {
                        list.add(0, AlertHistory(
                            it.alert.type,
                            it.alert.typeDisplay,
                            it.alert.id,
                            it.alert.timestamp,
                            it.alert.commandId,
                            it.alert.additionalData
                        ))
                    }
                    viewModel.notificationsState.value = list
                    if (isActiveCarAlert && activeCar != null && resolveVehicle3DModel(activeCar).assetPath != null) {
                        resolveTurnSignalPatternForAlert(it.alert.type)?.let { pattern ->
                            (requireActivity() as MainActivity).leaf3DHost.flashHazards(pattern)
                        }
                    }
                    showTopSnackAlert(if (it.alert.car != null) "${it.alert.car.nickname ?: it.alert.car.vin}: ${it.alert.typeDisplay}" else it.alert.typeDisplay, it.alert.additionalData)
                }
                is WSClientEvent.ServerAck -> Log.d("MainActivity", "Server acknowledged")
                is WSClientEvent.UpdatedCarInfo -> {
                    Log.d("MainActivity", "Car info updated: ${it.car.vin}")
                    if (it.car.vin == viewModel.uiState.value?.car?.vin)
                        viewModel.updateUiState(it.car)
                }
            }
        }
    }

    private fun showTopSnackAlert(title: String, message: String? = null) {
        val rootVw: View = requireActivity().findViewById(android.R.id.content)
        val snackbar = Snackbar.make(
            rootVw,
            "", // Empty message since we'll use a custom view
            Snackbar.LENGTH_LONG
        )


        // Apply Material 3 styling
        snackbar.setBackgroundTint(getColorAttr(com.google.android.material.R.attr.colorSurface, R.color.surface))
        snackbar.setActionTextColor(getColorAttr(com.google.android.material.R.attr.colorPrimaryContainer, R.color.primary))

        // Replace default Snackbar content with custom layout
        val snackbarView = snackbar.view
        val snackbarTextView = snackbarView.findViewById<TextView>(com.google.android.material.R.id.snackbar_text)
        snackbarTextView.visibility = View.GONE // Hide default text


        val customView = layoutInflater.inflate(R.layout.alert_snackbar_layout, null)
        val titleView = customView.findViewById<TextView>(R.id.snackbar_title)
        val subtitleView = customView.findViewById<TextView>(R.id.snackbar_subtitle)


        // Set title and subtitle text
        titleView.text = title
        message?.let {
            subtitleView.text = it
            subtitleView.visibility = View.VISIBLE
        }

        // Add custom view to Snackbar's ViewGroup
        snackbarView.setBackgroundColor(Color.TRANSPARENT)
        (snackbarView as ViewGroup).removeAllViews()
        snackbarView.addView(customView)

        // Position Snackbar at the top
        val params = snackbarView.layoutParams as FrameLayout.LayoutParams
        params.gravity = android.view.Gravity.TOP or android.view.Gravity.CENTER_HORIZONTAL
        params.topMargin = topMargin+64
        snackbarView.layoutParams = params

        // Show the Snackbar
        snackbar.show()
    }

    private fun performSignOut() {
        viewModel.signOut()
        WSClient.getInstance().disconnect()
        PreferencesHelper(requireContext()).clearAll()
        Handler().postDelayed({
            val i: Intent = requireContext().getPackageManager()
                .getLaunchIntentForPackage(context!!.getPackageName())!!
            i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            requireContext().startActivity(i)
            System.exit(0)
        }, 500)
    }

    private fun scrollHomeToTop() {
        val scroll = _binding?.mainContent ?: return
        scroll.isSmoothScrollingEnabled = false
        scroll.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        scroll.scrollTo(0, 0)
        scroll.post {
            scroll.scrollTo(0, 0)
            scroll.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        }
    }

    // Helper to resolve theme attribute colors with fallback
    private fun getColorAttr(attr: Int, fallback: Int): Int {
        val typedArray = requireContext().theme.obtainStyledAttributes(intArrayOf(attr))
        val color = typedArray.getColor(0, resources.getColor(fallback, requireContext().theme))
        typedArray.recycle()
        return color
    }

    override fun onResume() {
        super.onResume()
        if (scrollToTopOnReturn) {
            scrollToTopOnReturn = false
            scrollHomeToTop()
        }
        viewModel.uiState.value?.car?.let { car ->
            resolveVehicle3DModel(car).assetPath?.let {
                (requireActivity() as MainActivity).leaf3DHost
                    .claim(binding.carStatusRenderFrame, "home", Leaf3DPose.Status, interactive = true)
            }
        }
        viewModel.resetReconnectionAttempts()
        if (viewModel.uiState.value?.isFirstTimeLoading == false)
            viewModel.refreshCurrentCarInfo()
        if (serverReceiver != null) return
        serverReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.hasExtra("type")) {
                    try {
                        when (intent.getStringExtra("type")) {
                            "alert" -> {
                                onServerEvent(
                                    intent.getStringExtra("alert")?.let { alertStr ->
                                        WSClient.moshi.adapter(AlertHistoryFull::class.java)
                                            .fromJson(
                                                alertStr
                                            )?.let {
                                                WSClientEvent.Alert(
                                                    it
                                                )
                                            }
                                    }
                                )
                            }
                            "carInfo" -> {
                                onServerEvent(
                                    intent.getStringExtra("car")?.let { alertStr ->
                                        WSClient.moshi.adapter(Car::class.java)
                                            .fromJson(
                                                alertStr
                                            )?.let {
                                                WSClientEvent.UpdatedCarInfo(
                                                    it
                                                )
                                            }
                                    }
                                )
                            }
                            "connected" -> {
                                onServerEvent(WSClientEvent.Connected(intent.getBooleanExtra("silent", false)))
                            }
                            "disconnected" -> {
                                onServerEvent(WSClientEvent.Disconnected)
                            }
                            "reconnecting" -> {
                                onServerEvent(WSClientEvent.Reconnecting)
                            }
                            "serverAck" -> {
                                onServerEvent(WSClientEvent.ServerAck)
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

    fun showSettingsDialog() {
        val prefUtil = PreferencesHelper(requireContext())

        val view = layoutInflater.inflate(R.layout.settings_dialog, null)

        val textUsername = view.findViewById<TextView>(R.id.textUsername)
        val textAppVersion = view.findViewById<TextView>(R.id.textAppVersion)
        val toggleGroup = view.findViewById<MaterialButtonToggleGroup>(R.id.unitToggleGroup)
        val btnAuto = view.findViewById<MaterialButton>(R.id.btnAuto)
        val btnImperial = view.findViewById<MaterialButton>(R.id.btnImperial)
        val btnMetric = view.findViewById<MaterialButton>(R.id.btnMetric)

        textUsername.text = getString(
            R.string.settings_username,
            viewModel.accountInfoState.value?.username ?: prefUtil.username
        )

        val versionName = try {
            requireContext().packageManager
                .getPackageInfo(requireContext().packageName, 0).versionName
        } catch (_: PackageManager.NameNotFoundException) {
            "—"
        }
        textAppVersion.text = getString(R.string.app_version_format, versionName)

        // Set initial toggle state from saved preference
        val selectedId = when (prefUtil.units) {
            1 -> btnImperial.id
            2 -> btnMetric.id
            else -> btnAuto.id
        }
        toggleGroup.check(selectedId)

        toggleGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            prefUtil.units = when (checkedId) {
                btnImperial.id -> 1
                btnMetric.id -> 2
                else -> 0
            }
            viewModel.refreshCurrentCarInfo()
        }

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.settings)
            .setView(view)
            .setNegativeButton(R.string.close) { dlg, _ ->
                dlg.dismiss()
            }
            .setPositiveButton(R.string.sign_out) { dlg, _ ->
                dlg.dismiss()
                performSignOut()
            }
            .show()
    }

    override fun onDestroy() {
        super.onDestroy()
        serverReceiver?.let {
            context?.unregisterReceiver(it)
            serverReceiver = null
        }
    }

    class HomeTabsAdapter internal constructor(
        context: Context?,
        var mData: List<MenuItem>
    ) : RecyclerView.Adapter<HomeTabsAdapter.ViewHolder>() {
        private val mInflater: LayoutInflater
        private var mClickListener: ItemClickListener? = null

        init {
            mInflater = LayoutInflater.from(context)
        }

        // inflates the row layout from xml when needed
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val view = mInflater.inflate(R.layout.home_tab_view, parent, false)
            return ViewHolder(view, mClickListener)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val action = mData[position]
            holder.tabName.setText(action.title)
            holder.tabIcon.setImageResource(action.icon)
            holder.tabSubTitle.visibility = if (action.subTitle == null || action.subTitle!!.isEmpty()) View.GONE else View.VISIBLE
            holder.tabSubTitle.text = action.subTitle
            holder.clickListener = mClickListener
        }

        override fun getItemCount(): Int {
            return mData.size
        }

        class ViewHolder internal constructor(itemView: View, var clickListener: ItemClickListener?) : RecyclerView.ViewHolder(itemView),
            View.OnClickListener {
            val tabName: TextView = itemView.findViewById(R.id.tabName)
            val tabSubTitle: TextView = itemView.findViewById(R.id.tabExtraInfo)
            val tabIcon: ImageView = itemView.findViewById(R.id.tabIcon)

            init {
                itemView.setOnClickListener(this)
            }

            override fun onClick(view: View) {
                clickListener?.onItemClick(view, adapterPosition)
            }
        }

        fun setClickListener(itemClickListener: ItemClickListener?) {
            mClickListener = itemClickListener
        }

        interface ItemClickListener {
            fun onItemClick(view: View?, position: Int)
        }

        fun updateItems(newItems: List<MenuItem>) {
            mData = newItems
            notifyDataSetChanged()
        }
    }

    private class CarPickerItem(val car: CarSerializerList) {
        override fun toString(): String {
            return car.nickname ?: car.vin
        }
    }

    private class NavAdapter(
        context: Context,
        objects: List<CarPickerItem> = emptyList()
    ) : ArrayAdapter<CarPickerItem?>(
        context,
        android.R.layout.simple_spinner_item,
        objects as List<CarPickerItem?>
    ) {
        init {
            setDropDownViewResource(R.layout.menu_car)
        }

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val textView =
                View.inflate(context, android.R.layout.simple_spinner_item, null) as TextView
            textView.setText(getItem(position)?.toString())
            textView.textSize = 20F
            return textView
        }

        override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = convertView
                ?: LayoutInflater.from(context)
                    .inflate(
                        R.layout.menu_car, parent,
                        false
                    )
            row?.findViewById<TextView>(R.id.txt_title)?.text = getItem(position)?.car?.nickname
            row?.findViewById<TextView>(R.id.txt_vin)?.text = getItem(position)?.car?.vin
            row?.findViewById<TextView>(R.id.operatorName)?.text = getItem(position)?.car?.carrier ?: ""
            val signalDrawable = when (getItem(position)?.car?.signalLevel) {
                1 -> R.drawable.signal_1
                2 -> R.drawable.signal_2
                3 -> R.drawable.signal_3
                4 -> R.drawable.signal_3
                5 -> R.drawable.signal_4
                else -> R.drawable.signal_0
            }
            row?.findViewById<ImageView>(R.id.menu_signal_icon)?.setImageResource(signalDrawable)
            row?.findViewById<View>(R.id.menu_shared_access)?.visibility = if (getItem(position)?.car?.sharedAccess != null) {View.VISIBLE} else {View.GONE}
            return row!!
        }
    }

}
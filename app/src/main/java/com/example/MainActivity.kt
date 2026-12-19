package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.ShoppingBasket
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.CompareArrows
import androidx.compose.material.icons.outlined.ShoppingBasket
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.local.KiwiBasketDatabase
import com.example.data.remote.NzGroceryNetworkClient
import com.example.data.repository.BasketRepository
import com.example.data.repository.ManualPriceRepository
import com.example.data.repository.UserProfileRepository
import com.example.data.repository.WeightEstimateRepository
import com.example.ui.screens.BasketScreen
import com.example.ui.screens.CompareScreen
import com.example.ui.screens.WeightsAndStoresScreen
import com.example.ui.theme.KiwiBasketTheme
import com.example.ui.viewmodel.BasketViewModel
import com.example.ui.viewmodel.CompareViewModel
import com.example.ui.viewmodel.WeightsAndStoresViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()
        setContent {
            KiwiBasketTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    KiwiBasketAppRoot()
                }
            }
        }
    }
}

private enum class AppTab(
    val routeId: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    COMPARE("compare", R.string.nav_compare, Icons.Filled.CompareArrows, Icons.Outlined.CompareArrows),
    BASKET("basket", R.string.nav_basket, Icons.Filled.ShoppingBasket, Icons.Outlined.ShoppingBasket),
    WEIGHTS_AND_STORES("weights_and_stores", R.string.nav_weights, Icons.Filled.Tune, Icons.Outlined.Tune)
}

@Composable
fun KiwiBasketAppRoot() {
    MainFeatureShell()
}

@Composable
private fun MainFeatureShell() {
    val context = LocalContext.current
    var selectedTabName by rememberSaveable { mutableStateOf(AppTab.COMPARE.name) }
    val selectedTab = runCatching { AppTab.valueOf(selectedTabName) }.getOrDefault(AppTab.COMPARE)

    val compareViewModel: CompareViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val db = KiwiBasketDatabase.getInstance(app)
                CompareViewModel(
                    networkClient = NzGroceryNetworkClient.getInstance(app),
                    weightEstimateRepository = WeightEstimateRepository(db.weightEstimateDao()),
                    basketRepository = BasketRepository(db.basketDao()),
                    manualPriceRepository = ManualPriceRepository(db.manualPriceDao()),
                    userProfileRepository = UserProfileRepository(db.userProfileDao())
                )
            }
        }
    )

    val basketViewModel: BasketViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val db = KiwiBasketDatabase.getInstance(app)
                BasketViewModel(
                    basketRepository = BasketRepository(db.basketDao()),
                    weightEstimateRepository = WeightEstimateRepository(db.weightEstimateDao())
                )
            }
        }
    )

    val weightsAndStoresViewModel: WeightsAndStoresViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val db = KiwiBasketDatabase.getInstance(app)
                WeightsAndStoresViewModel(
                    userProfileRepository = UserProfileRepository(db.userProfileDao()),
                    weightEstimateRepository = WeightEstimateRepository(db.weightEstimateDao()),
                    manualPriceRepository = ManualPriceRepository(db.manualPriceDao()),
                    networkClient = NzGroceryNetworkClient.getInstance(app)
                )
            }
        }
    )

    LaunchedEffect(Unit) {
        val db = KiwiBasketDatabase.getInstance(context)
        runCatching {
            UserProfileRepository(db.userProfileDao()).ensureProfileInitialized()
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 840.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = {
                if (!useRail) {
                    NavigationBar {
                        AppTab.entries.forEach { tab ->
                            val isSelected = selectedTab == tab
                            NavigationBarItem(
                                selected = isSelected,
                                onClick = { selectedTabName = tab.name },
                                icon = {
                                    Icon(
                                        imageVector = if (isSelected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(id = tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(id = tab.labelRes)) },
                                modifier = Modifier.testTag("nav_tab_${tab.routeId}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail {
                        AppTab.entries.forEach { tab ->
                            val isSelected = selectedTab == tab
                            NavigationRailItem(
                                selected = isSelected,
                                onClick = { selectedTabName = tab.name },
                                icon = {
                                    Icon(
                                        imageVector = if (isSelected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(id = tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(id = tab.labelRes)) },
                                modifier = Modifier.testTag("nav_rail_${tab.routeId}")
                            )
                        }
                    }
                }

                when (selectedTab) {
                    AppTab.COMPARE -> CompareScreen(
                        viewModel = compareViewModel,
                        modifier = Modifier.weight(1f)
                    )
                    AppTab.BASKET -> BasketScreen(
                        viewModel = basketViewModel,
                        modifier = Modifier.weight(1f)
                    )
                    AppTab.WEIGHTS_AND_STORES -> WeightsAndStoresScreen(
                        viewModel = weightsAndStoresViewModel,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

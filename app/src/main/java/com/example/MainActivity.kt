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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.local.WeightCacheDatabase
import com.example.data.remote.NzGroceryNetworkClient
import com.example.data.repository.BasketRepository
import com.example.data.repository.ManualPriceRepository
import com.example.data.repository.UserProfileRepository
import com.example.data.repository.WeightEstimateRepository
import com.example.firebase.configureAppCheck
import com.example.ui.auth.AuthScreen
import com.example.ui.auth.signOutUser
import com.example.ui.screens.BasketScreen
import com.example.ui.screens.CompareScreen
import com.example.ui.screens.WeightsAndStoresScreen
import com.example.ui.theme.KiwiBasketTheme
import com.example.ui.viewmodel.BasketViewModel
import com.example.ui.viewmodel.CompareViewModel
import com.example.ui.viewmodel.WeightsAndStoresViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Mandatory Step 1: Configure Firebase App Check with launch intent before any UI or Firebase calls
        configureAppCheck(this, intent)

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

internal fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { auth ->
        trySend(auth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

@Composable
fun KiwiBasketAppRoot(auth: FirebaseAuth = Firebase.auth) {
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val user = currentUser

    if (user == null) {
        AuthScreen(onAuthSuccess = {})
    } else {
        key(user.uid) {
            MainFeatureShell(
                currentUserId = user.uid,
                userDisplayName = user.displayName ?: "Kiwi Shopper",
                userEmail = user.email
            )
        }
    }
}

@Composable
private fun MainFeatureShell(
    currentUserId: String,
    userDisplayName: String,
    userEmail: String?
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    var selectedTabName by rememberSaveable { mutableStateOf(AppTab.COMPARE.name) }
    val selectedTab = runCatching { AppTab.valueOf(selectedTabName) }.getOrDefault(AppTab.COMPARE)

    val compareViewModel: CompareViewModel = viewModel(
        key = "compare_$currentUserId",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val dbId = app.getString(R.string.firestore_database_id)
                val firestore = FirebaseFirestore.getInstance(dbId)
                val localDao = WeightCacheDatabase.getInstance(app).weightEstimateDao()
                CompareViewModel(
                    currentUserId = currentUserId,
                    networkClient = NzGroceryNetworkClient.getInstance(app),
                    weightEstimateRepository = WeightEstimateRepository(firestore, localDao),
                    basketRepository = BasketRepository(firestore),
                    manualPriceRepository = ManualPriceRepository(firestore),
                    userProfileRepository = UserProfileRepository(firestore)
                )
            }
        }
    )

    val basketViewModel: BasketViewModel = viewModel(
        key = "basket_$currentUserId",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val dbId = app.getString(R.string.firestore_database_id)
                val firestore = FirebaseFirestore.getInstance(dbId)
                val localDao = WeightCacheDatabase.getInstance(app).weightEstimateDao()
                BasketViewModel(
                    currentUserId = currentUserId,
                    basketRepository = BasketRepository(firestore),
                    weightEstimateRepository = WeightEstimateRepository(firestore, localDao)
                )
            }
        }
    )

    val weightsAndStoresViewModel: WeightsAndStoresViewModel = viewModel(
        key = "weights_$currentUserId",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val dbId = app.getString(R.string.firestore_database_id)
                val firestore = FirebaseFirestore.getInstance(dbId)
                val localDao = WeightCacheDatabase.getInstance(app).weightEstimateDao()
                WeightsAndStoresViewModel(
                    currentUserId = currentUserId,
                    userProfileRepository = UserProfileRepository(firestore),
                    weightEstimateRepository = WeightEstimateRepository(firestore, localDao),
                    manualPriceRepository = ManualPriceRepository(firestore),
                    networkClient = NzGroceryNetworkClient.getInstance(app)
                )
            }
        }
    )

    LaunchedEffect(currentUserId) {
        val dbId = context.applicationContext.getString(R.string.firestore_database_id)
        val firestore = FirebaseFirestore.getInstance(dbId)
        runCatching {
            UserProfileRepository(firestore).ensureProfileInitialized(currentUserId, userDisplayName)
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
                        userEmail = userEmail,
                        onSignOutClick = {
                            signOutUser(
                                credentialManager = credentialManager,
                                scope = scope
                            )
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

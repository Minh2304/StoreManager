package com.storemanager.afada.ui.navigation

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.storemanager.afada.ui.StoreViewModel
import com.storemanager.afada.ui.attendance.AttendanceScreen
import com.storemanager.afada.ui.auth.AuthScreen
import com.storemanager.afada.ui.auth.DatabaseListScreen
import com.storemanager.afada.ui.customer.CustomerScreen
import com.storemanager.afada.ui.dashboard.DashboardScreen
import com.storemanager.afada.ui.inventory.InventoryScreen
import com.storemanager.afada.ui.pos.PosScreen
import com.storemanager.afada.ui.report.BusinessReportScreen
import com.storemanager.afada.ui.report.CashbookScreen
import com.storemanager.afada.ui.report.OrderHistoryScreen
import com.storemanager.afada.ui.report.ReportAndSheetScreen

/**
 * Module điều hướng chính (Đã bỏ hoàn toàn thanh điều hướng dưới cùng Bottom Navigation Bar):
 * - Chỉ để lại màn hình Trang chủ làm trung tâm.
 * - Nút Cài đặt nằm ở góc trên bên phải của Trang chủ.
 * - Nhấn vào tên Cửa hàng ở góc trên bên trái để mở tùy chọn Quản lý Cửa hàng.
 */
@Composable
fun AfadaAppNavigation(viewModel: StoreViewModel) {
    val context = LocalContext.current
    val authState by viewModel.authState.collectAsState()
    val pendingConsentIntent by viewModel.pendingGoogleConsentIntent.collectAsState()

    LaunchedEffect(Unit) {
        viewModel.cleanupOldUpdateApks(context)
    }

    val googleConsentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        viewModel.onGoogleConsentResult(result.resultCode == Activity.RESULT_OK)
    }

    LaunchedEffect(pendingConsentIntent) {
        pendingConsentIntent?.let { intent ->
            viewModel.consumePendingConsentIntent()
            try {
                googleConsentLauncher.launch(intent)
            } catch (_: Exception) {
                viewModel.onGoogleConsentResult(false)
            }
        }
    }

    when {
        authState.loggedInEmail.isBlank() -> {
            AuthScreen(
                viewModel = viewModel,
                onLoginSuccess = {}
            )
        }
        authState.currentDbId.isBlank() -> {
            DatabaseListScreen(
                viewModel = viewModel,
                onDatabaseSelected = {},
                onLogout = {}
            )
        }
        else -> {
            AfadaMainStoreHost(viewModel = viewModel)
        }
    }
}

@Composable
fun AfadaMainStoreHost(viewModel: StoreViewModel) {
    val navController = rememberNavController()

    val navigateToRoute: (String) -> Unit = { route ->
        navController.navigate(route) {
            launchSingleTop = true
        }
    }

    NavHost(
        navController = navController,
        startDestination = "dashboard"
    ) {
        composable("dashboard") {
            DashboardScreen(
                viewModel = viewModel,
                onNavigate = navigateToRoute,
                onSwitchDatabase = { viewModel.switchDatabaseScreen() }
            )
        }
        composable("pos") {
            PosScreen(
                viewModel = viewModel,
                onBack = { navController.popBackStack() }
            )
        }
        composable("inventory") {
            InventoryScreen(
                viewModel = viewModel,
                onBack = { navController.popBackStack() }
            )
        }
        composable("customer") {
            CustomerScreen(
                viewModel = viewModel,
                onBack = { navController.popBackStack() }
            )
        }
        composable("report") {
            ReportAndSheetScreen(
                viewModel = viewModel,
                initialTab = 0,
                onBack = { navController.popBackStack() }
            )
        }
        composable("database_settings") {
            ReportAndSheetScreen(
                viewModel = viewModel,
                initialTab = 2,
                onBack = { navController.popBackStack() }
            )
        }
        composable("history") {
            OrderHistoryScreen(
                viewModel = viewModel,
                onBack = { navController.popBackStack() }
            )
        }
        composable("business_report") {
            BusinessReportScreen(
                viewModel = viewModel,
                onOpenCashbook = { navigateToRoute("cashbook") },
                onBack = { navController.popBackStack() }
            )
        }
        composable("cashbook") {
            CashbookScreen(
                viewModel = viewModel,
                onBack = { navController.popBackStack() }
            )
        }
        composable("attendance") {
            AttendanceScreen(
                viewModel = viewModel,
                onBack = { navController.popBackStack() }
            )
        }
    }
}

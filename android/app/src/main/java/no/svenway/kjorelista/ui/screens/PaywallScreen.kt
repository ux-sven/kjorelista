package no.svenway.kjorelista.ui.screens

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import no.svenway.kjorelista.R
import no.svenway.kjorelista.data.PlussException
import no.svenway.kjorelista.data.PlussOffers
import no.svenway.kjorelista.data.PlussOption
import no.svenway.kjorelista.data.PlussPlan
import no.svenway.kjorelista.data.PlussStore
import no.svenway.kjorelista.ui.Haptic
import no.svenway.kjorelista.ui.components.DialogMessage
import no.svenway.kjorelista.ui.components.MessageDialog
import no.svenway.kjorelista.ui.rememberHaptics
import no.svenway.kjorelista.ui.theme.Brand
import no.svenway.kjorelista.ui.theme.LocalAppColors

private val OnPurple = Color.White
private val OnPurpleMuted = Color.White.copy(alpha = 0.78f)

/**
 * Paywall for Kjørelista Pluss i appens lilla/gull-profil (fullskjermdialog).
 * [onUnlocked] kalles når Pluss er aktivt etter kjøp eller gjenoppretting (paywallen skal da lukkes).
 * Avbrutt kjøp er ikke en feil og gir ingen melding.
 */
@Composable
fun PlussPaywall(pluss: PlussStore, onDismiss: () -> Unit, onUnlocked: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        // Lyse systemikoner på den lilla bakgrunnen
        val view = LocalView.current
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { window ->
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = false
                    isAppearanceLightNavigationBars = false
                }
            }
        }
        PaywallContent(pluss, onDismiss, onUnlocked)
    }
}

@Composable
private fun PaywallContent(pluss: PlussStore, onDismiss: () -> Unit, onUnlocked: () -> Unit) {
    val activity = LocalActivity.current
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val offers by pluss.offers.collectAsStateWithLifecycle()
    val dark = LocalAppColors.current.background.luminanceIsDark()

    var selected by rememberSaveable { mutableStateOf(PlussPlan.ANNUAL) }
    var purchasing by remember { mutableStateOf(false) }
    var restoring by remember { mutableStateOf(false) }
    var showPrivacy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<DialogMessage?>(null) }

    val purchaseErrorTitle = stringResource(R.string.pluss_purchase_error)
    val restoreErrorTitle = stringResource(R.string.pluss_restore_error)
    val restoreNoneTitle = stringResource(R.string.pluss_restore_none_title)
    val restoreNone = stringResource(R.string.pluss_restore_none)

    LaunchedEffect(pluss) { pluss.loadOffers() }

    val options = (offers as? PlussOffers.Ready)?.options.orEmpty()
    // Årlig er forhåndsvalgt; finnes ikke valget i butikken, velges første tilgjengelige
    val selectedOption = options.firstOrNull { it.plan == selected } ?: options.firstOrNull()
    val busy = purchasing || restoring

    val gradient = if (dark) {
        Brush.verticalGradient(listOf(Brand.purple, Brand.purpleDark, Color(0xFF231C30)))
    } else {
        Brush.verticalGradient(listOf(Brand.purpleLight, Brand.purple, Brand.purpleDark))
    }

    Box(Modifier.fillMaxSize().background(gradient)) {
        Column(
            modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                IconButton(onClick = onDismiss, enabled = !purchasing) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.pluss_close), tint = OnPurple)
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .widthIn(max = 520.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Image(
                        painter = painterResource(R.drawable.app_logo),
                        contentDescription = null,
                        modifier = Modifier.size(72.dp).clip(RoundedCornerShape(18.dp)),
                    )
                    Image(
                        painter = painterResource(R.drawable.wordmark_gold),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.widthIn(max = 200.dp).fillMaxWidth(),
                    )
                    Text(
                        stringResource(R.string.pluss_title),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = Brand.gold,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        stringResource(R.string.pluss_subtitle),
                        style = MaterialTheme.typography.bodyLarge,
                        color = OnPurpleMuted,
                        textAlign = TextAlign.Center,
                    )
                }

                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Benefit(Icons.Outlined.PictureAsPdf, stringResource(R.string.pluss_benefit_pdf))
                    Benefit(Icons.Outlined.Description, stringResource(R.string.pluss_benefit_csv))
                    Benefit(Icons.Outlined.FavoriteBorder, stringResource(R.string.pluss_benefit_support))
                }

                when (val state = offers) {
                    PlussOffers.Loading -> Box(Modifier.fillMaxWidth().heightIn(min = 120.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Brand.gold)
                    }
                    PlussOffers.Unavailable -> InfoCard(stringResource(R.string.pluss_unavailable))
                    is PlussOffers.Error -> InfoCard(stringResource(R.string.pluss_load_error), stringResource(R.string.pluss_retry)) {
                        pluss.loadOffers()
                    }
                    is PlussOffers.Ready -> {
                        val savings = PlussStore.annualSavingsPercent(state.options)
                        Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            state.options.forEach { option ->
                                OptionCard(
                                    option = option,
                                    selected = option == selectedOption,
                                    savingsPercent = if (option.plan == PlussPlan.ANNUAL) savings else null,
                                    enabled = !busy,
                                ) {
                                    haptics(Haptic.LIGHT)
                                    selected = option.plan
                                }
                            }
                        }
                    }
                }
                if (pluss.isDemo) {
                    Text(
                        stringResource(R.string.pluss_demo_note),
                        style = MaterialTheme.typography.labelMedium,
                        color = Brand.gold,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            // Fast bunn: kjøpsknapp, vilkår og lenker
            Column(
                modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = {
                        val option = selectedOption ?: return@Button
                        if (activity == null || purchasing) return@Button
                        haptics(Haptic.MEDIUM)
                        purchasing = true
                        scope.launch {
                            try {
                                if (pluss.purchase(activity, option)) {
                                    haptics(Haptic.SUCCESS)
                                    onUnlocked()
                                }
                            } catch (e: PlussException) {
                                haptics(Haptic.ERROR)
                                message = DialogMessage(purchaseErrorTitle, e.message)
                            } finally {
                                purchasing = false
                            }
                        }
                    },
                    // Knappen beholder gullfargen mens kjøpet pågår (spinner i stedet for tekst)
                    enabled = selectedOption != null && !restoring,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Brand.gold,
                        contentColor = Brand.onGold,
                        disabledContainerColor = Brand.gold.copy(alpha = 0.4f),
                        disabledContentColor = Brand.onGold.copy(alpha = 0.6f),
                    ),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                ) {
                    if (purchasing) {
                        CircularProgressIndicator(color = Brand.onGold, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                    } else {
                        Text(stringResource(R.string.pluss_continue), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    }
                }

                if (selectedOption != null) {
                    Text(
                        stringResource(
                            if (selectedOption.plan == PlussPlan.LIFETIME) R.string.pluss_lifetime_note else R.string.pluss_auto_renew,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = OnPurpleMuted,
                        textAlign = TextAlign.Center,
                    )
                }

                Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        enabled = !busy && (pluss.isConfigured || pluss.isDemo),
                        onClick = {
                            restoring = true
                            scope.launch {
                                try {
                                    if (pluss.restore()) {
                                        haptics(Haptic.SUCCESS)
                                        onUnlocked()
                                    } else {
                                        message = DialogMessage(restoreNoneTitle, restoreNone)
                                    }
                                } catch (e: PlussException) {
                                    haptics(Haptic.ERROR)
                                    message = DialogMessage(restoreErrorTitle, e.message)
                                } finally {
                                    restoring = false
                                }
                            }
                        },
                    ) {
                        if (restoring) CircularProgressIndicator(color = OnPurple, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                        else Text(stringResource(R.string.pluss_restore), color = OnPurple)
                    }
                    Text("·", color = OnPurpleMuted)
                    TextButton(onClick = { showPrivacy = true }) {
                        Text(stringResource(R.string.privacy_title), color = OnPurple)
                    }
                }
            }
        }
    }

    if (showPrivacy) {
        Dialog(
            onDismissRequest = { showPrivacy = false },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) {
            val privacyView = LocalView.current
            val lightBars = !dark
            SideEffect {
                (privacyView.parent as? DialogWindowProvider)?.window?.let { window ->
                    WindowCompat.getInsetsController(window, privacyView).apply {
                        isAppearanceLightStatusBars = lightBars
                        isAppearanceLightNavigationBars = lightBars
                    }
                }
            }
            PrivacyScreen(onBack = { showPrivacy = false })
        }
    }

    message?.let { MessageDialog(it.title, it.message) { message = null } }
}

@Composable
private fun Benefit(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(
            modifier = Modifier.size(36.dp).background(Brand.gold.copy(alpha = 0.18f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = Brand.gold, modifier = Modifier.size(20.dp))
        }
        Text(text, style = MaterialTheme.typography.bodyLarge, color = OnPurple)
    }
}

@Composable
private fun OptionCard(
    option: PlussOption,
    selected: Boolean,
    savingsPercent: Int?,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val (planLabel, priceLabel) = when (option.plan) {
        PlussPlan.MONTHLY -> R.string.pluss_plan_monthly to R.string.pluss_price_monthly
        PlussPlan.ANNUAL -> R.string.pluss_plan_annual to R.string.pluss_price_annual
        PlussPlan.LIFETIME -> R.string.pluss_plan_lifetime to R.string.pluss_price_lifetime
    }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color.White.copy(alpha = if (selected) 0.16f else 0.07f),
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) Brand.gold else Color.White.copy(alpha = 0.22f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(
                if (selected) Icons.Filled.CheckCircle else Icons.Outlined.Circle,
                contentDescription = null,
                tint = if (selected) Brand.gold else OnPurpleMuted,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(planLabel), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = OnPurple)
                Text(stringResource(priceLabel, option.price), style = MaterialTheme.typography.bodyMedium, color = OnPurpleMuted)
            }
            if (savingsPercent != null) {
                Text(
                    stringResource(R.string.pluss_save_percent, savingsPercent),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = Brand.onGold,
                    modifier = Modifier.background(Brand.gold, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun InfoCard(text: String, action: String? = null, onAction: () -> Unit = {}) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color.White.copy(alpha = 0.08f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(text, style = MaterialTheme.typography.bodyLarge, color = OnPurple, textAlign = TextAlign.Center)
            if (action != null) TextButton(onClick = onAction) { Text(action, color = Brand.gold) }
        }
    }
}

private fun Color.luminanceIsDark(): Boolean = (red * 0.299f + green * 0.587f + blue * 0.114f) < 0.5f

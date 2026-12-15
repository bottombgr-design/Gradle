package org.netplatform.android.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import org.netplatform.android.R
import org.netplatform.designsystem.components.R as ComponentsR

const val NAV_BAR_TAG = "nav-bar"
const val NAV_RAIL_TAG = "nav-rail"

fun navItemTag(destination: Destination): String = "nav-${destination.route}"

/** Bottom bar on narrow windows, side rail on wide ones. */
@Composable
fun AppShell(
    current: Destination,
    onSelect: (Destination) -> Unit,
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (usesRail(maxWidth.value)) {
            Row(Modifier.fillMaxSize().safeDrawingPadding()) {
                NavigationRail(Modifier.testTag(NAV_RAIL_TAG)) {
                    Destination.primaries.forEach { item ->
                        NavigationRailItem(
                            selected = current.primary == item,
                            onClick = { onSelect(item) },
                            icon = { ItemIcon(item) },
                            label = { ItemLabel(item) },
                            modifier = Modifier.testTag(navItemTag(item)),
                        )
                    }
                }
                Box(Modifier.weight(1f)) { content() }
            }
        } else {
            Scaffold(
                bottomBar = {
                    NavigationBar(Modifier.testTag(NAV_BAR_TAG)) {
                        Destination.primaries.forEach { item ->
                            NavigationBarItem(
                                selected = current.primary == item,
                                onClick = { onSelect(item) },
                                icon = { ItemIcon(item) },
                                label = { ItemLabel(item) },
                                modifier = Modifier.testTag(navItemTag(item)),
                            )
                        }
                    }
                },
            ) { padding ->
                Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) { content() }
            }
        }
    }
}

// The label names the item, so the icon needs no description of its own.
@Composable
private fun ItemIcon(destination: Destination) {
    val icon = when (destination.primary) {
        Destination.DASHBOARD -> ComponentsR.drawable.ic_dashboard
        Destination.ENGINES -> ComponentsR.drawable.ic_engines
        Destination.SCANNER -> ComponentsR.drawable.ic_scanner
        Destination.APPLICATIONS -> ComponentsR.drawable.ic_apps
        else -> ComponentsR.drawable.ic_more
    }
    Icon(painterResource(icon), contentDescription = null)
}

@Composable
private fun ItemLabel(destination: Destination) {
    val label = when (destination.primary) {
        Destination.DASHBOARD -> R.string.nav_dashboard
        Destination.ENGINES -> R.string.nav_engines
        Destination.SCANNER -> R.string.nav_scanner
        Destination.APPLICATIONS -> R.string.nav_apps
        else -> R.string.nav_more
    }
    Text(stringResource(label), maxLines = 1, overflow = TextOverflow.Ellipsis)
}

package de.daywork.app.ui

import androidx.compose.foundation.layout.BoxScope

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.daywork.app.generated.resources.*
import de.daywork.app.platform.DesktopOptions
import de.daywork.app.state.AppState
import de.daywork.app.state.UiState
import de.daywork.app.ui.tasks.TaskActions
import de.daywork.app.ui.theme.colors
import org.jetbrains.compose.resources.stringResource

/** What every layout's frame needs from [AppShell]; state, dialogs and keys stay in the shell. */
class ShellScope(
    val ui: UiState, val state: AppState, val area: Area, val setArea: (Area) -> Unit, val open: (DialogRequest) -> Unit,
    val actions: TaskActions, val desktop: DesktopOptions?, val wide: Boolean, val navTick: Int, val onFocus: () -> Unit,
)

/** Layout „Klassisch“: navigation rail (wide) or bottom bar (phone), work card on top, „+“ button on the phone (1.3.0 as is). */
@Composable
fun BoxScope.ClassicFrame(s: ShellScope) {
    val ui = s.ui
    val state = s.state
    val open = s.open
    val wide = s.wide
    if (wide) {
        Row(Modifier.fillMaxSize()) {
            NavigationRail(containerColor = colors.canvas, modifier = Modifier.fillMaxHeight().width(72.dp)) {
                Area.entries.forEach { a ->
                    NavigationRailItem(
                        selected = a == s.area, onClick = { s.setArea(a) },
                        icon = { Icon(a.icon, contentDescription = null) },
                        label = { Text(stringResource(a.label)) },
                        colors = NavigationRailItemDefaults.colors(
                            selectedIconColor = colors.accent, selectedTextColor = colors.accent,
                            unselectedIconColor = colors.ink2, unselectedTextColor = colors.ink2, indicatorColor = colors.elevated,
                        ),
                    )
                }
            }
            Column(Modifier.weight(1f).fillMaxHeight()) {
                TopBar(ui, s.area, state, open, s.desktop, compact = false, onFocus = s.onFocus)
                WorkArea(ui, state, open, collapsed = false) { s.setArea(Area.REVIEW) }
                Box(Modifier.weight(1f).fillMaxWidth()) { AreaContent(s.area, ui, state, open, s.actions, wide = true) }
            }
        }
    } else {
        Column(Modifier.fillMaxSize()) {
            TopBar(ui, s.area, state, open, s.desktop, compact = true, onFocus = s.onFocus)
            WorkArea(ui, state, open, collapsed = s.area != Area.TODAY) { s.setArea(Area.REVIEW) }
            Box(Modifier.weight(1f).fillMaxWidth()) { AreaContent(s.area, ui, state, open, s.actions, wide = false) }
            NavigationBar(containerColor = colors.canvas) {
                Area.entries.forEach { a ->
                    NavigationBarItem(
                        selected = a == s.area, onClick = { s.setArea(a) },
                        icon = { Icon(a.icon, contentDescription = null) },
                        label = { Text(stringResource(a.label), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = colors.accent, selectedTextColor = colors.accent,
                            unselectedIconColor = colors.ink2, unselectedTextColor = colors.ink2, indicatorColor = colors.elevated,
                        ),
                    )
                }
            }
        }
    }
    val imeOpen = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
    if (!wide && !imeOpen) PlusButton(Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 96.dp), ui, open)
}


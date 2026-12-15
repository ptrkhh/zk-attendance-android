package io.github.ptrkhh.zkattendance.ui.dashboard

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.ptrkhh.zkattendance.ui.StatsModel
import io.github.ptrkhh.zkattendance.ui.menu.HiddenNotice
import io.github.ptrkhh.zkattendance.ui.overview.OverviewScreen
import io.github.ptrkhh.zkattendance.ui.theme.PageColumn
import io.github.ptrkhh.zkattendance.ui.today.TodayScreen
import io.github.ptrkhh.zkattendance.ui.trend.TrendScreen

/** Today, Overview and Trend on one page: two columns from 840 dp (Today on the left), otherwise one column in that order. */
@Composable
fun DashboardScreen(
    model: StatsModel, onPerson: (uid: String, from: String, through: String) -> Unit, onChangeHidden: () -> Unit, modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        if (maxWidth >= 840.dp) {
            Row(Modifier.fillMaxSize()) {
                PageColumn(Modifier.weight(1f)) {
                    HiddenNotice(model, onChangeHidden)
                    TodayScreen(model)
                }
                PageColumn(Modifier.weight(1.3f)) {
                    OverviewScreen(model, onPerson)
                    TrendScreen(model)
                }
            }
        } else {
            PageColumn {
                HiddenNotice(model, onChangeHidden)
                TodayScreen(model)
                OverviewScreen(model, onPerson)
                TrendScreen(model)
            }
        }
    }
}

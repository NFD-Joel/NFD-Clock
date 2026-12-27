package com.xaytag.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xaytag.app.core.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val DAY = DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.ENGLISH)

@Composable
fun WorldTab(model: ClockModel) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val now = Instant.ofEpochMilli(rememberNow())
    val here = ZoneId.systemDefault()
    val state = rememberLazyListState()
    val list = model.cities
    Box(Modifier.fillMaxSize()) {
        Column {
            MainHeader(model, "World", "Here it is ${now.atZone(here).format(DAY)}")
            Card(Modifier.padding(12.dp, 0.dp, 12.dp, 10.dp)) {
                Text(clock(context, now.atZone(here).toLocalTime()), Modifier.padding(16.dp, 14.dp, 16.dp, 0.dp), fontSize = 58.sp, lineHeight = 64.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1.5).sp, style = DIGITS)
                Text(cityName(here.id), Modifier.padding(16.dp, 0.dp, 16.dp, 14.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
            LazyColumn(Modifier.weight(1f).dragSelect(state, list, model.selected, { at -> state.indexAt(at)?.let(list::getOrNull) }) { model.selected = it }, state, PaddingValues(12.dp, 0.dp, 12.dp, 92.dp)) {
                items(list, { it }) { z ->
                    val on = z in model.selected
                    val zone = ZoneId.of(z)
                    Row(
                        Modifier.padding(bottom = 8.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(rowColor(on))
                            .selectable({ if (model.selected.isNotEmpty()) model.selected = if (on) model.selected - z else model.selected + z }) { model.selected += z }.semantics { selected = on }.padding(16.dp, 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(cityName(z), style = MaterialTheme.typography.titleMedium)
                            Text(difference(now, here, zone), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                        }
                        Text(clock(context, now.atZone(zone).toLocalTime()), fontSize = 28.sp, fontWeight = FontWeight.Bold, style = DIGITS)
                    }
                }
            }
        }
        if (model.selected.isEmpty()) Plus("Add city", Modifier.align(Alignment.BottomEnd)) { model.open(Screen.AddCity) }
    }
}

@Composable
fun AddCityScreen(model: ClockModel) {
    val context = LocalContext.current
    val now = Instant.ofEpochMilli(rememberNow(60_000))
    var query by remember { mutableStateOf("") }
    val all by produceState<List<City>>(emptyList()) { value = withContext(Dispatchers.Default) { model.places } }
    val found = remember(query, all) { search(all, query) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column(Modifier.fillMaxSize().imePadding()) {
        BackHeader("Add city", null, model::back)
        Card(Modifier.padding(12.dp, 0.dp, 12.dp, 10.dp)) {
            TextField(
                query, { query = it }, Modifier.fillMaxWidth().focusRequester(focus), placeholder = { Text("City or country") }, singleLine = true, textStyle = MaterialTheme.typography.titleMedium,
                colors = Color.Transparent.let { TextFieldDefaults.colors(focusedContainerColor = it, unfocusedContainerColor = it, focusedIndicatorColor = it, unfocusedIndicatorColor = it) },
            )
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(12.dp, 0.dp, 12.dp, 16.dp)) {
            items(found, { it.zone }) { c ->
                Row(
                    Modifier.padding(bottom = 6.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainerLow).clickable { model.addCity(c) }.padding(16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(c.name, style = MaterialTheme.typography.titleMedium)
                        Text(c.country, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    }
                    Text(clock(context, now.atZone(ZoneId.of(c.zone)).toLocalTime()), style = MaterialTheme.typography.titleMedium.merge(DIGITS))
                }
            }
            if (found.isEmpty() && query.isNotBlank()) item { Text("Not found. Only one or a few larger cities per time zone are known, so try the country.", Modifier.padding(8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

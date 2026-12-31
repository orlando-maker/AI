package com.orlandonell.tailtrack.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.orlandonell.tailtrack.model.Airport
import com.orlandonell.tailtrack.ui.theme.TailTheme

/** Search by ident, IATA code, name or city; tap a result to choose it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AirportPickerSheet(title: String, onDismiss: () -> Unit, onPick: (Airport) -> Unit) {
    val container = rememberContainer()
    var query by remember { mutableStateOf("") }
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val results = remember(query) { container.airports.search(query) }
    val c = TailTheme.colors
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = c.paper) {
        Column(Modifier.fillMaxHeight(0.9f).padding(horizontal = 16.dp)) {
            Text(title, style = androidx.compose.material3.MaterialTheme.typography.titleLarge, color = c.ink)
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(top = 12.dp), singleLine = true,
                placeholder = { Text("KSQL, SQL, San Carlos…") }, leadingIcon = { Icon(Icons.Filled.Search, null) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters))
            LazyColumn(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                items(results, key = { it.ident }) { a ->
                    Row(Modifier.fillMaxWidth().clickable { onPick(a); onDismiss() }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(a.ident, Modifier.width(64.dp), fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = c.accent)
                        Column {
                            Text(a.name, color = c.ink, fontWeight = FontWeight.Medium)
                            val sub = a.locationDescription
                            if (sub.isNotEmpty()) Text(sub, color = c.secondary, style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                        }
                    }
                    HorizontalDivider(color = c.hairline)
                }
                if (query.isNotBlank() && results.isEmpty()) item {
                    Text("No airports match \"$query\".", Modifier.padding(24.dp), color = c.secondary)
                }
            }
        }
    }
}

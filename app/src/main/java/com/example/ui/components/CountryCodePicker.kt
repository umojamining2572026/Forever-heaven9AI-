package com.example.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.ui.theme.Cyan400
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.Obsidian800

data class CountryCodeOption(
    val iso: String,
    val name: String,
    val dialCode: String,
    val flag: String,
)

val ALL_COUNTRIES: List<CountryCodeOption> = listOf(
    CountryCodeOption("BI", "Burundi", "+257", "🇧🇮"),
    CountryCodeOption("RW", "Rwanda", "+250", "🇷🇼"),
    CountryCodeOption("CD", "DR Congo", "+243", "🇨🇩"),
    CountryCodeOption("TZ", "Tanzania", "+255", "🇹🇿"),
    CountryCodeOption("KE", "Kenya", "+254", "🇰🇪"),
    CountryCodeOption("UG", "Uganda", "+256", "🇺🇬"),
    CountryCodeOption("US", "United States", "+1", "🇺🇸"),
    CountryCodeOption("CA", "Canada", "+1", "🇨🇦"),
    CountryCodeOption("BE", "Belgium", "+32", "🇧🇪"),
    CountryCodeOption("FR", "France", "+33", "🇫🇷"),
    CountryCodeOption("GB", "United Kingdom", "+44", "🇬🇧"),
    CountryCodeOption("DE", "Germany", "+49", "🇩🇪"),
    CountryCodeOption("CH", "Switzerland", "+41", "🇨🇭"),
    CountryCodeOption("NL", "Netherlands", "+31", "🇳🇱"),
    CountryCodeOption("IT", "Italy", "+39", "🇮🇹"),
    CountryCodeOption("ES", "Spain", "+34", "🇪🇸"),
    CountryCodeOption("PT", "Portugal", "+351", "🇵🇹"),
    CountryCodeOption("SE", "Sweden", "+46", "🇸🇪"),
    CountryCodeOption("NO", "Norway", "+47", "🇳🇴"),
    CountryCodeOption("DK", "Denmark", "+45", "🇩🇰"),
    CountryCodeOption("FI", "Finland", "+358", "🇫🇮"),
    CountryCodeOption("PL", "Poland", "+48", "🇵🇱"),
    CountryCodeOption("IE", "Ireland", "+353", "🇮🇪"),
    CountryCodeOption("AT", "Austria", "+43", "🇦🇹"),
    CountryCodeOption("GR", "Greece", "+30", "🇬🇷"),
    CountryCodeOption("TR", "Turkey", "+90", "🇹🇷"),
    CountryCodeOption("ZA", "South Africa", "+27", "🇿🇦"),
    CountryCodeOption("NG", "Nigeria", "+234", "🇳🇬"),
    CountryCodeOption("GH", "Ghana", "+233", "🇬🇭"),
    CountryCodeOption("CM", "Cameroon", "+237", "🇨🇲"),
    CountryCodeOption("CG", "Republic of Congo", "+242", "🇨🇬"),
    CountryCodeOption("CI", "Ivory Coast", "+225", "🇨🇮"),
    CountryCodeOption("SN", "Senegal", "+221", "🇸🇳"),
    CountryCodeOption("ET", "Ethiopia", "+251", "🇪🇹"),
    CountryCodeOption("SO", "Somalia", "+252", "🇸🇴"),
    CountryCodeOption("DJ", "Djibouti", "+253", "🇩🇯"),
    CountryCodeOption("SS", "South Sudan", "+211", "🇸🇸"),
    CountryCodeOption("SD", "Sudan", "+249", "🇸🇩"),
    CountryCodeOption("EG", "Egypt", "+20", "🇪🇬"),
    CountryCodeOption("MA", "Morocco", "+212", "🇲🇦"),
    CountryCodeOption("DZ", "Algeria", "+213", "🇩🇿"),
    CountryCodeOption("TN", "Tunisia", "+216", "🇹🇳"),
    CountryCodeOption("LY", "Libya", "+218", "🇱🇾"),
    CountryCodeOption("ZM", "Zambia", "+260", "🇿🇲"),
    CountryCodeOption("ZW", "Zimbabwe", "+263", "🇿🇼"),
    CountryCodeOption("MW", "Malawi", "+265", "🇲🇼"),
    CountryCodeOption("MZ", "Mozambique", "+258", "🇲🇿"),
    CountryCodeOption("AO", "Angola", "+244", "🇦🇴"),
    CountryCodeOption("BW", "Botswana", "+267", "🇧🇼"),
    CountryCodeOption("NA", "Namibia", "+264", "🇳🇦"),
    CountryCodeOption("MG", "Madagascar", "+261", "🇲🇬"),
    CountryCodeOption("MU", "Mauritius", "+230", "🇲🇺"),
    CountryCodeOption("GA", "Gabon", "+241", "🇬🇦"),
    CountryCodeOption("GQ", "Equatorial Guinea", "+240", "🇬🇶"),
    CountryCodeOption("CF", "Central African Republic", "+236", "🇨🇫"),
    CountryCodeOption("TD", "Chad", "+235", "🇹🇩"),
    CountryCodeOption("NE", "Niger", "+227", "🇳🇪"),
    CountryCodeOption("ML", "Mali", "+223", "🇲🇱"),
    CountryCodeOption("BF", "Burkina Faso", "+226", "🇧🇫"),
    CountryCodeOption("BJ", "Benin", "+229", "🇧🇯"),
    CountryCodeOption("TG", "Togo", "+228", "🇹🇬"),
    CountryCodeOption("GN", "Guinea", "+224", "🇬🇳"),
    CountryCodeOption("SL", "Sierra Leone", "+232", "🇸🇱"),
    CountryCodeOption("LR", "Liberia", "+231", "🇱🇷"),
    CountryCodeOption("MR", "Mauritania", "+222", "🇲🇷"),
    CountryCodeOption("GM", "Gambia", "+220", "🇬🇲"),
    CountryCodeOption("GW", "Guinea-Bissau", "+245", "🇬🇼"),
    CountryCodeOption("CV", "Cape Verde", "+238", "🇨🇻"),
    CountryCodeOption("ST", "Sao Tome & Principe", "+239", "🇸🇹"),
    CountryCodeOption("SC", "Seychelles", "+248", "🇸🇨"),
    CountryCodeOption("KM", "Comoros", "+269", "🇰🇲"),
    CountryCodeOption("LS", "Lesotho", "+266", "🇱🇸"),
    CountryCodeOption("SZ", "Eswatini", "+268", "🇸🇿"),
    CountryCodeOption("ER", "Eritrea", "+291", "🇪🇷"),
    CountryCodeOption("RE", "Reunion", "+262", "🇷🇪"),
    CountryCodeOption("IN", "India", "+91", "🇮🇳"),
    CountryCodeOption("CN", "China", "+86", "🇨🇳"),
    CountryCodeOption("JP", "Japan", "+81", "🇯🇵"),
    CountryCodeOption("KR", "South Korea", "+82", "🇰🇷"),
    CountryCodeOption("PK", "Pakistan", "+92", "🇵🇰"),
    CountryCodeOption("BD", "Bangladesh", "+880", "🇧🇩"),
    CountryCodeOption("ID", "Indonesia", "+62", "🇮🇩"),
    CountryCodeOption("PH", "Philippines", "+63", "🇵🇭"),
    CountryCodeOption("VN", "Vietnam", "+84", "🇻🇳"),
    CountryCodeOption("TH", "Thailand", "+66", "🇹🇭"),
    CountryCodeOption("MY", "Malaysia", "+60", "🇲🇾"),
    CountryCodeOption("SG", "Singapore", "+65", "🇸🇬"),
    CountryCodeOption("LK", "Sri Lanka", "+94", "🇱🇰"),
    CountryCodeOption("NP", "Nepal", "+977", "🇳🇵"),
    CountryCodeOption("AE", "United Arab Emirates", "+971", "🇦🇪"),
    CountryCodeOption("SA", "Saudi Arabia", "+966", "🇸🇦"),
    CountryCodeOption("QA", "Qatar", "+974", "🇶🇦"),
    CountryCodeOption("KW", "Kuwait", "+965", "🇰🇼"),
    CountryCodeOption("OM", "Oman", "+968", "🇴🇲"),
    CountryCodeOption("BH", "Bahrain", "+973", "🇧🇭"),
    CountryCodeOption("IL", "Israel", "+972", "🇮🇱"),
    CountryCodeOption("JO", "Jordan", "+962", "🇯🇴"),
    CountryCodeOption("LB", "Lebanon", "+961", "🇱🇧"),
    CountryCodeOption("IQ", "Iraq", "+964", "🇮🇶"),
    CountryCodeOption("IR", "Iran", "+98", "🇮🇷"),
    CountryCodeOption("AF", "Afghanistan", "+93", "🇦🇫"),
    CountryCodeOption("BR", "Brazil", "+55", "🇧🇷"),
    CountryCodeOption("MX", "Mexico", "+52", "🇲🇽"),
    CountryCodeOption("AR", "Argentina", "+54", "🇦🇷"),
    CountryCodeOption("CO", "Colombia", "+57", "🇨🇴"),
    CountryCodeOption("CL", "Chile", "+56", "🇨🇱"),
    CountryCodeOption("PE", "Peru", "+51", "🇵🇪"),
    CountryCodeOption("VE", "Venezuela", "+58", "🇻🇪"),
    CountryCodeOption("EC", "Ecuador", "+593", "🇪🇨"),
    CountryCodeOption("BO", "Bolivia", "+591", "🇧🇴"),
    CountryCodeOption("PY", "Paraguay", "+595", "🇵🇾"),
    CountryCodeOption("UY", "Uruguay", "+598", "🇺🇾"),
    CountryCodeOption("CR", "Costa Rica", "+506", "🇨🇷"),
    CountryCodeOption("PA", "Panama", "+507", "🇵🇦"),
    CountryCodeOption("GT", "Guatemala", "+502", "🇬🇹"),
    CountryCodeOption("HT", "Haiti", "+509", "🇭🇹"),
    CountryCodeOption("DO", "Dominican Republic", "+1809", "🇩🇴"),
    CountryCodeOption("JM", "Jamaica", "+1876", "🇯🇲"),
    CountryCodeOption("CU", "Cuba", "+53", "🇨🇺"),
    CountryCodeOption("AU", "Australia", "+61", "🇦🇺"),
    CountryCodeOption("NZ", "New Zealand", "+64", "🇳🇿"),
    CountryCodeOption("RU", "Russia", "+7", "🇷🇺"),
    CountryCodeOption("UA", "Ukraine", "+380", "🇺🇦"),
    CountryCodeOption("RO", "Romania", "+40", "🇷🇴"),
    CountryCodeOption("CZ", "Czechia", "+420", "🇨🇿"),
    CountryCodeOption("HU", "Hungary", "+36", "🇭🇺"),
    CountryCodeOption("BG", "Bulgaria", "+359", "🇧🇬"),
    CountryCodeOption("RS", "Serbia", "+381", "🇷🇸"),
    CountryCodeOption("HR", "Croatia", "+385", "🇭🇷"),
    CountryCodeOption("SK", "Slovakia", "+421", "🇸🇰"),
    CountryCodeOption("SI", "Slovenia", "+386", "🇸🇮"),
    CountryCodeOption("LT", "Lithuania", "+370", "🇱🇹"),
    CountryCodeOption("LV", "Latvia", "+371", "🇱🇻"),
    CountryCodeOption("EE", "Estonia", "+372", "🇪🇪"),
    CountryCodeOption("LU", "Luxembourg", "+352", "🇱🇺"),
    CountryCodeOption("IS", "Iceland", "+354", "🇮🇸"),
    CountryCodeOption("CY", "Cyprus", "+357", "🇨🇾"),
    CountryCodeOption("MT", "Malta", "+356", "🇲🇹"),
)

@Composable
fun CountryCodePickerButton(
    selected: CountryCodeOption,
    onSelect: (CountryCodeOption) -> Unit,
    modifier: Modifier = Modifier,
    testTag: String = "country_code_picker_button",
) {
    var showDialog by remember { mutableStateOf(false) }

    OutlinedButton(
        onClick = { showDialog = true },
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.height(52.dp).testTag(testTag),
    ) {
        Text(text = "${selected.flag} ${selected.dialCode}", fontFamily = JetBrainsMonoFontFamily)
        Icon(imageVector = Icons.Rounded.ArrowDropDown, contentDescription = "Pick country code")
    }

    if (showDialog) {
        var query by remember { mutableStateOf("") }
        val filtered = remember(query) {
            val q = query.trim().lowercase()
            if (q.isEmpty()) ALL_COUNTRIES
            else ALL_COUNTRIES.filter {
                it.name.lowercase().contains(q) ||
                    it.dialCode.contains(q) ||
                    it.iso.lowercase().contains(q)
            }
        }
        AlertDialog(
            onDismissRequest = { showDialog = false },
            containerColor = Obsidian800,
            title = { Text("Select Country Code") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("Search country or +code...") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("country_search_input"),
                    )
                    LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                        items(filtered, key = { "${it.iso}_${it.dialCode}" }) { option ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onSelect(option)
                                        showDialog = false
                                    }
                                    .padding(vertical = 12.dp, horizontal = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "${option.flag}  ${option.name}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = option.dialCode,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = Cyan400,
                                )
                            }
                            HorizontalDivider()
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                }
            },
            confirmButton = {
                TextButton(onClick = { showDialog = false }) { Text("Close") }
            },
        )
    }
}

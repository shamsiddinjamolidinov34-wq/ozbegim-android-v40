package uz.barchasibittada

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * «Rasmiy manzillar» ekrani: diniy va 18+ mavzudagi savollar bo'yicha murojaat qilinadigan O'zbekistondagi rasmiy manzillar.
 * Ma'lumotlar [Official.ORGS] ro'yxatidan olinadi; qo'ng'iroq, sayt, Telegram va pochta tugmalari shundan yasaladi.
 */
@Composable
fun OfficialScreen() {
    BackHandler { Ui.sub = "" }
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        TextButton(onClick = { Ui.sub = "" }) { Text("Orqaga: sozlamalar") }
        Heading("Rasmiy manzillar")
        Body(
            "Diniy va 18+ mavzudagi savollarga ilova javob bermaydi: bu cheklov doim yoniq. " +
                "Bunday savollar bo'yicha O'zbekistondagi quyidagi rasmiy manzillarga murojaat qiling."
        )
        Hint(
            "Ma'lumotlar " + Official.CHECKED + "da ochiq rasmiy manbalardan tekshirilgan. Telefon raqami, ish vaqti yoki manzil " +
                "o'zgargan bo'lishi mumkin: shubha bo'lsa, tashkilotning rasmiy saytidan aniqlashtiring."
        )
        SubHeading("Diniy savollar")
        for (o in Official.forTopic(Guard.RELIGION)) OrgCard(o)
        SubHeading("18+ mavzular, sog'liq va bolalar himoyasi")
        for (o in Official.forTopic(Guard.ADULT)) OrgCard(o)
    }
}

@Composable
private fun OrgCard(o: Official.Org) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(o.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Hint(o.about)
            for (item in o.items) {
                Body(item.text)
                if (item.url.isNotEmpty()) {
                    OBtn(if (item.button.isNotEmpty()) item.button else item.text, { Platform.openUrl(item.url) })
                }
            }
        }
    }
}

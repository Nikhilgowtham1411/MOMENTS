package com.moments.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val terms = listOf(
    "Who can join" to "Moments is only for people aged 18 or older.",
    "Be real" to "Use your own name and face. Fake identities, pretending to be someone else, harassment, sexual or violent content, scams and anything illegal are not allowed. The team may reject verification, remove posts or delete accounts that break these rules.",
    "Meeting people" to "A badge means a check was passed. It is not a promise that a person is safe. Meet in public places, tell a friend your plan, and never send money or share OTPs, tickets or your home address.",
    "What we keep" to "Your name, ID, mail address, gender, card, posts, moments, follows and requests. Changes of name and ID are recorded. If you turn on Show me, an approximate location (about 500 m) is kept and never shown to others. If you allow Location all the time, it is also refreshed while the app is closed, about every 15 minutes, until you choose Hide me. Chat words are encrypted on your phone.",
    "Selfies" to "A selfie is sent to the Moments team when you ask for the Verified badge. It is erased when approved. A rejected selfie is kept for up to 30 days so the team can review the decision, then erased.",
    "Who can see" to "The Moments team can see your mail, name and ID history, verification status and any selfie waiting for review. With a private account, only people you accept see your posts, moments and card extras; your name, ID and photo stay findable.",
    "Services used" to "Cloudflare stores the data, Google Firebase delivers notifications, and face detection runs on your phone with Google ML Kit. Covers of shared reels are loaded from Instagram.",
    "Your choice" to "You can delete your account and its data in Settings at any time. Questions: find.ur.moments@gmail.com",
)

/** The rules and what happens to people's data, in plain words. */
@Composable
fun TermsLink() {
    var open by remember { mutableStateOf(false) }
    TextButton({ open = true }) { Text("Terms & conditions and privacy", color = Pop) }
    if (open) AlertDialog(onDismissRequest = { open = false }, containerColor = Sheet, title = { Text("Terms and privacy") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                terms.forEach { (title, words) ->
                    Text(title, color = Color.White, fontWeight = FontWeight.Bold)
                    Text(words, fontSize = 13.sp)
                }
            }
        },
        confirmButton = { TextButton({ open = false }) { Text("Close", color = Pop) } })
}

package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R

/**
 * Layar awal. Setiap pemain memakai HP sendiri: satu HP membuat meja (bankir, ikut bermain),
 * HP lain bergabung sebagai pemain.
 */
@Composable
fun HomeScreen(
    canResume: Boolean,
    onBecomeBanker: () -> Unit,
    onResumeAsBanker: () -> Unit,
    onJoinAsPlayer: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp)
    ) {
        Text("Bankir Monopoli", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Image(
            painter = painterResource(R.drawable.img_board_hero),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(24.dp))
        )
        Text(
            "Setiap pemain memakai HP sendiri. Satu orang menjadi bankir dan membuat meja; " +
                "pemain lain bergabung lewat Bluetooth / Wi-Fi tanpa internet.",
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 560.dp)
        )
        Spacer(modifier = Modifier.height(4.dp))
        HomeButton(
            label = "Jadi Bankir — Buat Meja",
            icon = Icons.Rounded.AccountBalance,
            primary = true,
            onClick = onBecomeBanker,
            tag = "home_become_banker"
        )
        HomeButton(
            label = "Gabung sebagai Pemain",
            icon = Icons.Rounded.Groups,
            primary = false,
            onClick = onJoinAsPlayer,
            tag = "home_join_player"
        )
        if (canResume) {
            TextButton(onClick = onResumeAsBanker, modifier = Modifier.testTag("home_resume_banker")) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Lanjutkan permainan terakhir sebagai bankir")
            }
        }
    }
}

@Composable
private fun HomeButton(label: String, icon: ImageVector, primary: Boolean, onClick: () -> Unit, tag: String) {
    val modifier = Modifier
        .widthIn(max = 560.dp)
        .fillMaxWidth()
        .height(56.dp)
        .testTag(tag)
    val content: @Composable () -> Unit = {
        Icon(icon, contentDescription = null)
        Spacer(modifier = Modifier.width(10.dp))
        Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    }
    if (primary) {
        Button(onClick = onClick, shape = RoundedCornerShape(16.dp), modifier = modifier) { content() }
    } else {
        OutlinedButton(onClick = onClick, shape = RoundedCornerShape(16.dp), modifier = modifier) { content() }
    }
}

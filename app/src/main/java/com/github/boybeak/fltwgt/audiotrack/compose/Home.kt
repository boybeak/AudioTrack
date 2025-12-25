package com.github.boybeak.fltwgt.audiotrack.compose

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.github.boybeak.fltwgt.audiotrack.AudioTrackManager

@Composable
fun Home(modifier: Modifier) {
    Column(
        modifier = modifier
    ) {
        Button(
            onClick = {
                AudioTrackManager.getInstance().playWhiteNoise()
            }
        ) {
            Text("White Noise")
        }

        Button(
            onClick = {
                AudioTrackManager.getInstance().playSineWave(0.5)
            }
        ) {
            Text("Sine Wave")
        }

        Button(
            onClick = {
                AudioTrackManager.getInstance().stopPlayback()
            }
        ) {
            Text("Stop")
        }
    }
}

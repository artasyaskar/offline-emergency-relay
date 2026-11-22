package com.afternet.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.afternet.protocol.QrMatrix

@Composable
fun QrCodeCanvas(
    matrix: QrMatrix,
    modifier: Modifier = Modifier,
    displaySize: Dp = 220.dp,
    description: String = "Offline AFTERNET QR relay packet",
) {
    Box(
        modifier = modifier
            .background(Color.White, RoundedCornerShape(12.dp))
            .border(1.dp, Color(0xFFD5DFDD), RoundedCornerShape(12.dp))
            .padding(10.dp)
            .semantics { contentDescription = description },
    ) {
        Canvas(modifier = Modifier.size(displaySize)) {
            val quietModules = 4
            val totalModules = matrix.size + quietModules * 2
            val cellSize = size.width / totalModules
            drawRect(color = Color.White, size = size)
            for (y in 0 until matrix.size) {
                for (x in 0 until matrix.size) {
                    if (matrix.get(x, y)) {
                        drawRect(
                            color = Color(0xFF0D1B2A),
                            topLeft = Offset((x + quietModules) * cellSize, (y + quietModules) * cellSize),
                            size = Size(cellSize + 0.5f, cellSize + 0.5f),
                        )
                    }
                }
            }
        }
    }
}

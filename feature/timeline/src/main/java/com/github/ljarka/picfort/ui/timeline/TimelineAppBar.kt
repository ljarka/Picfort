package com.github.ljarka.picfort.ui.timeline

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import com.github.ljarka.picfort.core.ui.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimelineAppBar(
    scrollBehavior: TopAppBarScrollBehavior,
    onSettingsClick: () -> Unit,
    onSearchClick: () -> Unit,
    onAlbumsClick: () -> Unit,
    onVideosClick: () -> Unit = {},
    onPeopleClick: () -> Unit = {},
    modifier: Modifier = Modifier,
    /** Over a photo backdrop (T-107): let it show through. */
    transparent: Boolean = false,
) {
    TopAppBar(
        modifier = modifier,
        colors = if (transparent) {
            TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Transparent,
                scrolledContainerColor = Color.Transparent,
            )
        } else {
            TopAppBarDefaults.topAppBarColors()
        },
        title = {
            Text(text = "Timeline")
        },
        actions = {
            IconButton(onClick = onSearchClick) {
                Icon(Icons.Default.Search, contentDescription = "Search")
            }
            IconButton(onClick = onPeopleClick) {
                Icon(Icons.Default.Person, contentDescription = "People")
            }
            IconButton(onClick = onVideosClick) {
                Icon(ImageVector.vectorResource(R.drawable.ic_video_library), contentDescription = "Videos")
            }
            IconButton(onClick = onAlbumsClick) {
                Icon(ImageVector.vectorResource(R.drawable.ic_album), contentDescription = "Albums")
            }
            IconButton(onClick = onSettingsClick) {
                Icon(Icons.Default.Settings, contentDescription = "Settings")
            }
        },
        scrollBehavior = scrollBehavior,
    )
}

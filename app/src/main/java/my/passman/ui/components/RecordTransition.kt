package my.passman.ui.components

import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.ui.geometry.Rect

/**
 * How a record's name and icon fly between the list and the record. A spring, since where they
 * land moves while the record's pane slides in, and a spring follows a moving target where a
 * timed animation would start over; a stiff one, so that one opened from the bottom of the list
 * lands with the rest of its screen rather than after it.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
val RecordBoundsTransform =
    BoundsTransform { _, _ ->
        spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
            visibilityThreshold = Rect.VisibilityThreshold,
        )
    }

package app.galeria.ui

import androidx.compose.ui.test.SemanticsMatcher

/** The viewer, if its current item is the one named [name]. */
internal fun showsItem(name: String) = SemanticsMatcher.expectValue(ViewerItemKey, name)

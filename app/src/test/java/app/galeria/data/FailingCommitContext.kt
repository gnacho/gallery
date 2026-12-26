package app.galeria.data

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences

/** Preferences that, like the real ones on a full disk, change in memory but report that commit() failed. */
internal class FailingCommitContext(base: Context) : ContextWrapper(base) {
    var failing = true

    override fun getApplicationContext(): Context = this

    override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
        val real = super.getSharedPreferences(name, mode)
        return object : SharedPreferences by real {
            override fun edit(): SharedPreferences.Editor = Editor(real.edit())
        }
    }

    private inner class Editor(private val real: SharedPreferences.Editor) : SharedPreferences.Editor by real {
        override fun putString(key: String, value: String?) = apply { real.putString(key, value) }
        override fun putStringSet(key: String, values: Set<String>?) = apply { real.putStringSet(key, values) }
        override fun remove(key: String) = apply { real.remove(key) }
        override fun commit(): Boolean = real.commit() && !failing
    }
}

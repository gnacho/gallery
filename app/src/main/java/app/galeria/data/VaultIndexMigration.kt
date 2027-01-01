package app.galeria.data

import java.io.IOException

/** [finished] is false if there is more to do another time, also because writing a record failed just now. */
class VaultIndexMigrationResult(val finished: Boolean)

/**
 * Moves the sealed entries of the plaintext index into records. Entries whose files have not been converted
 * yet stay in the plaintext document, so a vault that is abandoned before the file migration can still read
 * them with the old key. Records are written and read back one at a time, and only then removed from the
 * document in one commit, so the cost is linear and an entry is never in no place.
 */
internal class VaultIndexMigration(
    private val plaintextEntries: () -> List<VaultEntry>,
    private val damagedDocuments: () -> Set<String>,
    private val unreadableDocument: () -> String?,
    private val migrateEntry: (VaultEntry) -> Boolean,
    private val removeEntries: (Set<String>) -> Unit,
    private val migrateDocument: (String) -> Unit,
    private val migrateUnreadable: (String) -> Unit,
) {
    fun run(goOn: () -> Boolean): VaultIndexMigrationResult {
        val verified = mutableSetOf<String>()
        for (entry in plaintextEntries()) {
            if (!goOn()) return VaultIndexMigrationResult(finished = false)
            try {
                if (migrateEntry(entry)) verified += entry.fileName
            } catch (_: IOException) {
                // A full disk or a busy Keystore would fail for the next entry too. The file migration
                // assumes a whole, migrated index, so it must not run until this one is done.
                return VaultIndexMigrationResult(finished = false)
            }
        }
        if (verified.isNotEmpty()) {
            try {
                removeEntries(verified)
            } catch (_: IOException) {
                return VaultIndexMigrationResult(finished = false)
            }
        }
        unreadableDocument()?.let { document ->
            if (!goOn()) return VaultIndexMigrationResult(finished = false)
            try {
                migrateUnreadable(document)
            } catch (_: IOException) {
                return VaultIndexMigrationResult(finished = false)
            }
        }
        for (document in damagedDocuments()) {
            if (!goOn()) return VaultIndexMigrationResult(finished = false)
            try {
                migrateDocument(document)
            } catch (_: IOException) {
                return VaultIndexMigrationResult(finished = false)
            }
        }
        return VaultIndexMigrationResult(finished = true)
    }
}

package app.galeria.data

/** What was made with this app: collages, instant prints, films, edited copies, trims and UltraHDR exports. */
object Creations {
    // The app also puts copies and received files in its folder, so the folder alone does not tell.
    private val names = Regex("""(Collage|Edicion|Instantanea|Pelicula)_\d+.*|.+-(recorte|hdr)( \(\d+\))?\.\w+""")

    /** [items] with their own folders, as MediaStore gives them. */
    fun of(items: List<MediaItem>): List<MediaItem> =
        items.filter { it.bucketName == "Galeria" && names.matches(it.displayName) }
}

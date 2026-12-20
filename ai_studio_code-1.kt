package cu.catastro.offline.data

/**
 * Jerarquía de entidades inspeccionables en el mapa catastral.
 */
enum class TipoElemento(val etiqueta: String) {
    CONSTRUCCION("Construcción"),
    SUBPARCELA("Subparcela"),
    PARCELA("Parcela"),
    FINCA("Finca")
}

/**
 * Ficha detallada de la entidad seleccionada. Excluye por diseño
 * campos privados relativos a propietarios y poseedores.
 */
data class ElementoDetalle(
    val tipo: TipoElemento,
    val miPrinx: String,
    val titulo: String,
    val direccionOUbicacion: String,
    val areaTotal: String,
    val areaConstruida: String = "",
    val tipoUso: String = "",
    val derrotero: String,
    val atributosExtra: Map<String, String> = emptyMap()
)

/**
 * Elemento indexado para la barra de búsqueda superior.
 */
data class ResultadoBusqueda(
    val id: String,
    val tipo: TipoElemento,
    val textoPrincipal: String,
    val textoSecundario: String,
    val latitud: Double,
    val longitud: Double
)

/**
 * Representación en memoria de las geometrías GeoJSON para MapLibre.
 */
data class CapasGeoJson(
    val parcelas: String = "",
    val construcciones: String = "",
    val subparcelas: String = "",
    val fincas: String = "",
    val lineas: String = ""
)
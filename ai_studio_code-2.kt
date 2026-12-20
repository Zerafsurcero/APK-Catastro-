package cu.catastro.offline.data

import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.locationtech.jts.geom.Geometry
import org.locationtech.jts.io.WKTReader
import java.io.File

class CatastroDatabase(private val dbFile: File) {

    private fun getDb(): SQLiteDatabase {
        return SQLiteDatabase.openDatabase(
            dbFile.absolutePath,
            null,
            SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS
        )
    }

    // --- CARGA DE CAPAS A GEOJSON ---

    suspend fun exportarCapas(): CapasGeoJson = withContext(Dispatchers.IO) {
        val db = getDb()
        val reader = WKTReader()
        try {
            val parcelasJson = cargarParcelasGeoJson(db, reader)
            val construccionesJson = cargarConstruccionesGeoJson(db, reader)
            val subparcelasJson = cargarSubparcelasGeoJson(db, reader)
            val fincasJson = cargarFincasGeoJson(db, reader)
            val lineasJson = cargarLineasGeoJson(db, reader)

            CapasGeoJson(
                parcelas = parcelasJson,
                construcciones = construccionesJson,
                subparcelas = subparcelasJson,
                fincas = fincasJson,
                lineas = lineasJson
            )
        } finally {
            db.close()
        }
    }

    private fun cargarParcelasGeoJson(db: SQLiteDatabase, reader: WKTReader): String {
        val sb = StringBuilder("""{"type":"FeatureCollection","features":[""")
        val sql = """
            SELECT wkt_geom, mi_prinx, direccion, tipouso, tipoparc, manzana 
            FROM "Catastro APK — Parcelas Map" 
            WHERE wkt_geom IS NOT NULL
        """.trimIndent()

        db.rawQuery(sql, null).use { c ->
            var first = true
            while (c.moveToNext()) {
                val wkt = c.getString(0) ?: continue
                val prinx = c.getString(1) ?: ""
                val uso = c.getString(3) ?: ""
                val parc = c.getString(4) ?: ""

                val color = resolverColorPorUso(uso, parc)

                try {
                    val geom = reader.read(wkt)
                    val geomJson = geometryToGeoJson(geom)
                    if (!first) sb.append(",")
                    first = false
                    sb.append("""{"type":"Feature","properties":{"id":"$prinx","fill_color":"$color"},"geometry":$geomJson}""")
                } catch (_: Exception) {}
            }
        }
        sb.append("]}")
        return sb.toString()
    }

    private fun cargarConstruccionesGeoJson(db: SQLiteDatabase, reader: WKTReader): String {
        val sb = StringBuilder("""{"type":"FeatureCollection","features":[""")
        val sql = """SELECT wkt_geom, mi_prinx FROM "Catastro APK — Construcciones Map" WHERE wkt_geom IS NOT NULL"""
        db.rawQuery(sql, null).use { c ->
            var first = true
            while (c.moveToNext()) {
                val wkt = c.getString(0) ?: continue
                val prinx = c.getString(1) ?: ""
                try {
                    val geom = reader.read(wkt)
                    val geomJson = geometryToGeoJson(geom)
                    if (!first) sb.append(",")
                    first = false
                    sb.append("""{"type":"Feature","properties":{"id":"$prinx"},"geometry":$geomJson}""")
                } catch (_: Exception) {}
            }
        }
        sb.append("]}")
        return sb.toString()
    }

    private fun cargarSubparcelasGeoJson(db: SQLiteDatabase, reader: WKTReader): String {
        val sb = StringBuilder("""{"type":"FeatureCollection","features":[""")
        val sql = """SELECT wkt_geom, mi_prinx FROM "Catastro APK — Subparcelas" WHERE wkt_geom IS NOT NULL"""
        db.rawQuery(sql, null).use { c ->
            var first = true
            while (c.moveToNext()) {
                val wkt = c.getString(0) ?: continue
                val prinx = c.getString(1) ?: ""
                try {
                    val geom = reader.read(wkt)
                    val geomJson = geometryToGeoJson(geom)
                    if (!first) sb.append(",")
                    first = false
                    sb.append("""{"type":"Feature","properties":{"id":"$prinx"},"geometry":$geomJson}""")
                } catch (_: Exception) {}
            }
        }
        sb.append("]}")
        return sb.toString()
    }

    private fun cargarFincasGeoJson(db: SQLiteDatabase, reader: WKTReader): String {
        val sb = StringBuilder("""{"type":"FeatureCollection","features":[""")
        val sql = """SELECT wkt_geom, mi_prinx FROM "Catastro APK — Fincas Map" WHERE wkt_geom IS NOT NULL"""
        db.rawQuery(sql, null).use { c ->
            var first = true
            while (c.moveToNext()) {
                val wkt = c.getString(0) ?: continue
                val prinx = c.getString(1) ?: ""
                try {
                    val geom = reader.read(wkt)
                    val geomJson = geometryToGeoJson(geom)
                    if (!first) sb.append(",")
                    first = false
                    sb.append("""{"type":"Feature","properties":{"id":"$prinx"},"geometry":$geomJson}""")
                } catch (_: Exception) {}
            }
        }
        sb.append("]}")
        return sb.toString()
    }

    private fun cargarLineasGeoJson(db: SQLiteDatabase, reader: WKTReader): String {
        val sb = StringBuilder("""{"type":"FeatureCollection","features":[""")
        val queries = listOf(
            """SELECT wkt_geom, mi_prinx FROM "Catastro APK — Acera Map" WHERE wkt_geom IS NOT NULL""",
            """SELECT wkt_geom, mi_prinx FROM "Catastro APK — Simb lineales" WHERE wkt_geom IS NOT NULL"""
        )
        var first = true
        for (sql in queries) {
            try {
                db.rawQuery(sql, null).use { c ->
                    while (c.moveToNext()) {
                        val wkt = c.getString(0) ?: continue
                        val prinx = c.getString(1) ?: ""
                        try {
                            val geom = reader.read(wkt)
                            val geomJson = geometryToGeoJson(geom)
                            if (!first) sb.append(",")
                            first = false
                            sb.append("""{"type":"Feature","properties":{"id":"$prinx"},"geometry":$geomJson}""")
                        } catch (_: Exception) {}
                    }
                }
            } catch (_: Exception) {}
        }
        sb.append("]}")
        return sb.toString()
    }

    // --- CONSULTAS RELACIONALES DE DETALLE ---

    suspend fun obtenerDetalleConstruccion(miPrinx: String): ElementoDetalle? = withContext(Dispatchers.IO) {
        val db = getDb()
        try {
            var nombre = "Construcción"
            var area = "0.0"
            var idParcela = ""
            val sql = """SELECT nombre, area, idparcela FROM "Catastro APK — Construcciones Map" WHERE LOWER(mi_prinx) = LOWER(?) LIMIT 1"""
            db.rawQuery(sql, arrayOf(miPrinx)).use { c ->
                if (c.moveToFirst()) {
                    nombre = c.getString(0) ?: "Construcción"
                    area = c.getString(1) ?: "0.0"
                    idParcela = c.getString(2) ?: ""
                } else return@withContext null
            }
            ElementoDetalle(
                tipo = TipoElemento.CONSTRUCCION,
                miPrinx = miPrinx,
                titulo = nombre,
                direccionOUbicacion = if (idParcela.isNotBlank()) "Parcela Asociada: $idParcela" else "Zona Urbana",
                areaTotal = "$area m² (Techo)",
                derrotero = "Las construcciones individuales no poseen derrotero perimetral independiente.",
                atributosExtra = mapOf("ID Parcela" to idParcela).filterValues { it.isNotBlank() }
            )
        } finally {
            db.close()
        }
    }

    suspend fun obtenerDetalleSubparcela(miPrinx: String): ElementoDetalle? = withContext(Dispatchers.IO) {
        val db = getDb()
        try {
            var direccion = "Sin dirección"
            var area = "0.0"
            var parcelaPadre = ""
            val sqlMap = """SELECT direccion, area, parcela FROM "Catastro APK — Subparcelas" WHERE LOWER(mi_prinx) = LOWER(?) LIMIT 1"""
            db.rawQuery(sqlMap, arrayOf(miPrinx)).use { c ->
                if (c.moveToFirst()) {
                    direccion = c.getString(0) ?: "Sin dirección"
                    area = c.getString(1) ?: "0.0"
                    parcelaPadre = c.getString(2) ?: ""
                } else return@withContext null
            }

            var derrotero = "Derrotero no registrado en esta versión"
            val sqlDatos = """SELECT Derrotero, Ubicacion FROM "Subparcelas Datos" WHERE LOWER(MI_PRINX) = LOWER(?) LIMIT 1"""
            db.rawQuery(sqlDatos, arrayOf(miPrinx)).use { c ->
                if (c.moveToFirst()) {
                    c.getString(0)?.let { if (it.isNotBlank()) derrotero = it }
                    c.getString(1)?.let { if (it.isNotBlank() && direccion == "Sin dirección") direccion = it }
                }
            }

            ElementoDetalle(
                tipo = TipoElemento.SUBPARCELA,
                miPrinx = miPrinx,
                titulo = "Subparcela: $miPrinx",
                direccionOUbicacion = direccion,
                areaTotal = "$area m²",
                derrotero = derrotero,
                atributosExtra = mapOf("Parcela Principal" to parcelaPadre).filterValues { it.isNotBlank() }
            )
        } finally {
            db.close()
        }
    }

    suspend fun obtenerDetalleParcela(miPrinx: String): ElementoDetalle? = withContext(Dispatchers.IO) {
        val db = getDb()
        try {
            var direccion = "Sin dirección"
            var supTotal = "0.0"
            var supConst = "0.0"
            var tipoParc = ""
            var tipoUso = ""
            var manzana = ""

            val sqlMap = """
                SELECT direccion, suptotal, supconst, tipoparc, tipouso, manzana 
                FROM "Catastro APK — Parcelas Map" 
                WHERE LOWER(mi_prinx) = LOWER(?) LIMIT 1
            """.trimIndent()

            db.rawQuery(sqlMap, arrayOf(miPrinx)).use { c ->
                if (c.moveToFirst()) {
                    direccion = c.getString(0) ?: "Sin dirección"
                    supTotal = c.getString(1) ?: "0.0"
                    supConst = c.getString(2) ?: "0.0"
                    tipoParc = c.getString(3) ?: ""
                    tipoUso = c.getString(4) ?: ""
                    manzana = c.getString(5) ?: ""
                } else return@withContext null
            }

            var derrotero = "Derrotero no registrado en esta versión"
            val sqlDatos = """SELECT Derrotero, Ubicacion FROM "Parcelas Datos" WHERE LOWER(MI_PRINX) = LOWER(?) LIMIT 1"""
            db.rawQuery(sqlDatos, arrayOf(miPrinx)).use { c ->
                if (c.moveToFirst()) {
                    c.getString(0)?.let { if (it.isNotBlank()) derrotero = it }
                    c.getString(1)?.let { if (it.isNotBlank() && direccion == "Sin dirección") direccion = it }
                }
            }

            ElementoDetalle(
                tipo = TipoElemento.PARCELA,
                miPrinx = miPrinx,
                titulo = "Parcela: $miPrinx",
                direccionOUbicacion = direccion,
                areaTotal = "$supTotal m²",
                areaConstruida = "$supConst m²",
                tipoUso = if (tipoUso.isNotBlank()) tipoUso else tipoParc,
                derrotero = derrotero,
                atributosExtra = mapOf(
                    "Tipo de Parcela" to tipoParc,
                    "Manzana" to manzana
                ).filterValues { it.isNotBlank() }
            )
        } finally {
            db.close()
        }
    }

    suspend fun obtenerDetalleFinca(miPrinx: String): ElementoDetalle? = withContext(Dispatchers.IO) {
        val db = getDb()
        try {
            var nombre = "Finca"
            var direccion = "Zona rural"
            var area = "0.0"
            var tipoFinca = ""

            val sqlMap = """SELECT nombre, direccion, area, tipofinca FROM "Catastro APK — Fincas Map" WHERE LOWER(mi_prinx) = LOWER(?) LIMIT 1"""
            db.rawQuery(sqlMap, arrayOf(miPrinx)).use { c ->
                if (c.moveToFirst()) {
                    nombre = c.getString(0) ?: "Finca"
                    direccion = c.getString(1) ?: "Zona rural"
                    area = c.getString(2) ?: "0.0"
                    tipoFinca = c.getString(3) ?: ""
                } else return@withContext null
            }

            var derrotero = "Derrotero no registrado en esta versión"
            val sqlDatos = """SELECT Derrotero FROM "Finca datos" WHERE LOWER(MI_PRINX) = LOWER(?) LIMIT 1"""
            db.rawQuery(sqlDatos, arrayOf(miPrinx)).use { c ->
                if (c.moveToFirst()) {
                    c.getString(0)?.let { if (it.isNotBlank()) derrotero = it }
                }
            }

            ElementoDetalle(
                tipo = TipoElemento.FINCA,
                miPrinx = miPrinx,
                titulo = "$nombre ($miPrinx)",
                direccionOUbicacion = direccion,
                areaTotal = "$area m²",
                derrotero = derrotero,
                atributosExtra = mapOf("Tipo de Finca" to tipoFinca).filterValues { it.isNotBlank() }
            )
        } finally {
            db.close()
        }
    }

    // --- BUSCADOR MULTICRITERIO CON COORDENADAS ---

    suspend fun buscar(query: String): List<ResultadoBusqueda> = withContext(Dispatchers.IO) {
        val resultados = mutableListOf<ResultadoBusqueda>()
        val db = getDb()
        val reader = WKTReader()
        val pattern = "%${query.trim()}%"

        try {
            // 1. Buscar en Parcelas
            val sqlParc = """
                SELECT mi_prinx, COALESCE(direccion, 'Sin dirección'), COALESCE(manzana, ''), wkt_geom 
                FROM "Catastro APK — Parcelas Map" 
                WHERE LOWER(mi_prinx) LIKE LOWER(?) 
                   OR (direccion IS NOT NULL AND LOWER(direccion) LIKE LOWER(?)) 
                   OR (manzana IS NOT NULL AND LOWER(manzana) LIKE LOWER(?))
                LIMIT 15
            """.trimIndent()
            db.rawQuery(sqlParc, arrayOf(pattern, pattern, pattern)).use { c ->
                while (c.moveToNext()) {
                    val prinx = c.getString(0) ?: ""
                    val dir = c.getString(1) ?: ""
                    val mzn = c.getString(2) ?: ""
                    val wkt = c.getString(3) ?: continue
                    try {
                        val geom = reader.read(wkt)
                        val centroid = geom.centroid
                        resultados.add(
                            ResultadoBusqueda(
                                id = prinx,
                                tipo = TipoElemento.PARCELA,
                                textoPrincipal = "Parcela: $prinx",
                                textoSecundario = "$dir ${if (mzn.isNotBlank()) "(Mzn $mzn)" else ""}".trim(),
                                latitud = centroid.y,
                                longitud = centroid.x
                            )
                        )
                    } catch (_: Exception) {}
                }
            }

            // 2. Buscar en Fincas
            val sqlFincas = """
                SELECT mi_prinx, COALESCE(nombre, 'Finca'), COALESCE(direccion, ''), wkt_geom 
                FROM "Catastro APK — Fincas Map" 
                WHERE LOWER(mi_prinx) LIKE LOWER(?) 
                   OR (nombre IS NOT NULL AND LOWER(nombre) LIKE LOWER(?))
                LIMIT 10
            """.trimIndent()
            db.rawQuery(sqlFincas, arrayOf(pattern, pattern)).use { c ->
                while (c.moveToNext()) {
                    val prinx = c.getString(0) ?: ""
                    val nom = c.getString(1) ?: ""
                    val dir = c.getString(2) ?: ""
                    val wkt = c.getString(3) ?: continue
                    try {
                        val geom = reader.read(wkt)
                        val centroid = geom.centroid
                        resultados.add(
                            ResultadoBusqueda(
                                id = prinx,
                                tipo = TipoElemento.FINCA,
                                textoPrincipal = "Finca: $nom",
                                textoSecundario = "ID: $prinx | $dir".trim(),
                                latitud = centroid.y,
                                longitud = centroid.x
                            )
                        )
                    } catch (_: Exception) {}
                }
            }
        } finally {
            db.close()
        }
        resultados
    }

    // --- CONVERSORES INTERNOS ---

    private fun resolverColorPorUso(tipoUso: String, tipoParc: String): String {
        val clave = (tipoUso.ifBlank { tipoParc }).lowercase()
        return when {
            clave.contains("viv") || clave.contains("habit") || clave.contains("resid") -> "#FFF59D" // Amarillo claro
            clave.contains("comerc") || clave.contains("serv") -> "#90CAF9"                          // Azul claro
            clave.contains("vacio") || clave.contains("yermo") || clave.contains("terr") -> "#A5D6A7"// Verde claro
            clave.contains("ind") || clave.contains("fabr") || clave.contains("tall") -> "#CE93D8"   // Violeta claro
            clave.contains("estat") || clave.contains("soc") || clave.contains("inst") -> "#FFCC80"  // Naranja claro
            else -> "#D7CCC8"                                                                        // Gris tierra por defecto
        }
    }

    private fun geometryToGeoJson(geom: Geometry): String {
        return when (geom.geometryType) {
            "Point" -> """{"type":"Point","coordinates":[${geom.coordinate.x},${geom.coordinate.y}]}"""
            "LineString" -> {
                val coords = geom.coordinates.joinToString(",") { "[${it.x},${it.y}]" }
                """{"type":"LineString","coordinates":[$coords]}"""
            }
            "MultiLineString" -> {
                val lines = (0 until geom.numGeometries).joinToString(",") { i ->
                    val coords = geom.getGeometryN(i).coordinates.joinToString(",") { "[${it.x},${it.y}]" }
                    "[$coords]"
                }
                """{"type":"MultiLineString","coordinates":[$lines]}"""
            }
            "Polygon" -> {
                val outer = geom.coordinates.joinToString(",") { "[${it.x},${it.y}]" }
                """{"type":"Polygon","coordinates":[[$outer]]}"""
            }
            "MultiPolygon" -> {
                val polys = (0 until geom.numGeometries).joinToString(",") { i ->
                    val coords = geom.getGeometryN(i).coordinates.joinToString(",") { "[${it.x},${it.y}]" }
                    "[[$coords]]"
                }
                """{"type":"MultiPolygon","coordinates":[$polys]}"""
            }
            else -> "{}"
        }
    }
}
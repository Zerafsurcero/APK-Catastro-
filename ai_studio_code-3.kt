package cu.catastro.offline

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cu.catastro.offline.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.maplibre.android.geometry.LatLng
import java.io.File
import java.io.FileOutputStream
import kotlin.math.*

class CatastroViewModel(application: Application) : AndroidViewModel(application) {

    private val _dbCargada = MutableStateFlow(false)
    val dbCargada: StateFlow<Boolean> = _dbCargada

    private val _cargando = MutableStateFlow(false)
    val cargando: StateFlow<Boolean> = _cargando

    private val _detalleSeleccionado = MutableStateFlow<ElementoDetalle?>(null)
    val detalleSeleccionado: StateFlow<ElementoDetalle?> = _detalleSeleccionado

    private val _resultadosBusqueda = MutableStateFlow<List<ResultadoBusqueda>>(emptyList())
    val resultadosBusqueda: StateFlow<List<ResultadoBusqueda>>(emptyList()) = _resultadosBusqueda

    // GeoJSON en memoria
    var capas = CapasGeoJson()
        private set

    // Herramienta de medición
    private val _modoMedicion = MutableStateFlow(false)
    val modoMedicion: StateFlow<Boolean> = _modoMedicion

    private val _puntosMedicion = MutableStateFlow<List<LatLng>>(emptyList())
    val puntosMedicion: StateFlow<List<LatLng>> = _puntosMedicion

    private val _distanciaMedicion = MutableStateFlow(0.0)
    val distanciaMedicion: StateFlow<Double> = _distanciaMedicion

    private var catastroDb: CatastroDatabase? = null
    private val localGpkg = File(application.filesDir, "catastro_local.gpkg")

    init {
        if (localGpkg.exists() && localGpkg.length() > 0) {
            catastroDb = CatastroDatabase(localGpkg)
            procesarCapas()
        }
    }

    fun importarGeoPackage(uri: Uri) {
        viewModelScope.launch {
            _cargando.value = true
            withContext(Dispatchers.IO) {
                getApplication<Application>().contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(localGpkg).use { output ->
                        input.copyTo(output)
                    }
                }
            }
            catastroDb = CatastroDatabase(localGpkg)
            procesarCapas()
        }
    }

    private fun procesarCapas() {
        viewModelScope.launch {
            _cargando.value = true
            catastroDb?.let { db ->
                capas = db.exportarCapas()
                _dbCargada.value = true
            }
            _cargando.value = false
        }
    }

    fun seleccionarElemento(id: String, tipo: TipoElemento) {
        viewModelScope.launch {
            _detalleSeleccionado.value = when (tipo) {
                TipoElemento.CONSTRUCCION -> catastroDb?.obtenerDetalleConstruccion(id)
                TipoElemento.SUBPARCELA -> catastroDb?.obtenerDetalleSubparcela(id)
                TipoElemento.PARCELA -> catastroDb?.obtenerDetalleParcela(id)
                TipoElemento.FINCA -> catastroDb?.obtenerDetalleFinca(id)
            }
        }
    }

    fun cerrarDetalle() {
        _detalleSeleccionado.value = null
    }

    fun ejecutarBusqueda(query: String) {
        if (query.trim().length < 2) {
            _resultadosBusqueda.value = emptyList()
            return
        }
        viewModelScope.launch {
            _resultadosBusqueda.value = catastroDb?.buscar(query) ?: emptyList()
        }
    }

    fun limpiarBusqueda() {
        _resultadosBusqueda.value = emptyList()
    }

    // --- REGLA DE MEDICIÓN (HAVERSINE) ---

    fun toggleModoMedicion() {
        _modoMedicion.value = !_modoMedicion.value
        if (!_modoMedicion.value) {
            limpiarMedicion()
        }
    }

    fun agregarPuntoMedicion(latLng: LatLng) {
        val lista = _puntosMedicion.value.toMutableList()
        lista.add(latLng)
        _puntosMedicion.value = lista

        if (lista.size > 1) {
            var acum = 0.0
            for (i in 0 until lista.size - 1) {
                acum += calcularHaversine(
                    lista[i].latitude, lista[i].longitude,
                    lista[i + 1].latitude, lista[i + 1].longitude
                )
            }
            _distanciaMedicion.value = acum
        }
    }

    fun limpiarMedicion() {
        _puntosMedicion.value = emptyList()
        _distanciaMedicion.value = 0.0
    }

    private fun calcularHaversine(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371000.0 // Metros
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
                sin(dLon / 2).pow(2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return r * c
    }

    // --- EXPORTACIÓN DE FICHA A PDF NATIVO ---

    fun exportarFichaPdf(context: Context, d: ElementoDetalle) {
        viewModelScope.launch(Dispatchers.IO) {
            val pdfDoc = PdfDocument()
            val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create() // Formato A4
            val page = pdfDoc.startPage(pageInfo)
            val canvas: Canvas = page.canvas

            val pTitulo = Paint().apply { color = Color.BLACK; textSize = 18f; isFakeBoldText = true }
            val pSub = Paint().apply { color = Color.DKGRAY; textSize = 12f; isFakeBoldText = true }
            val pTexto = Paint().apply { color = Color.BLACK; textSize = 10f }
            val pAviso = Paint().apply { color = Color.RED; textSize = 8.5f; isFakeBoldText = true }
            val pFirma = Paint().apply { color = Color.DKGRAY; textSize = 8.5f }

            var y = 50f
            canvas.drawText("FICHA DE CONSULTA TÉCNICA CATASTRAL", 40f, y, pTitulo)
            y += 24f
            canvas.drawText("Identificador Único (MI_PRINX): ${d.miPrinx}", 40f, y, pSub)
            y += 18f
            canvas.drawText("Tipo de Elemento: ${d.tipo.etiqueta}", 40f, y, pTexto)
            y += 15f
            canvas.drawText("Dirección / Ubicación: ${d.direccionOUbicacion}", 40f, y, pTexto)
            y += 15f
            canvas.drawText("Área Total de Parcela: ${d.areaTotal}", 40f, y, pTexto)
            if (d.areaConstruida.isNotBlank()) {
                y += 15f
                canvas.drawText("Área Construida Registrada: ${d.areaConstruida}", 40f, y, pTexto)
            }
            if (d.tipoUso.isNotBlank()) {
                y += 15f
                canvas.drawText("Uso Registrado: ${d.tipoUso}", 40f, y, pTexto)
            }

            d.atributosExtra.forEach { (k, v) ->
                y += 15f
                canvas.drawText("$k: $v", 40f, y, pTexto)
            }

            y += 30f
            canvas.drawText("DERROTERO Y LINDEROS TÉCNICOS", 40f, y, pSub)
            y += 18f

            // Partición de líneas para texto largo de derrotero
            val maxAncho = 515f
            val palabras = d.derrotero.split(" ")
            var linea = ""
            for (p in palabras) {
                val test = if (linea.isEmpty()) p else "$linea $p"
                if (pTexto.measureText(test) < maxAncho) {
                    linea = test
                } else {
                    canvas.drawText(linea, 40f, y, pTexto)
                    y += 14f
                    linea = p
                }
            }
            if (linea.isNotEmpty()) {
                canvas.drawText(linea, 40f, y, pTexto)
                y += 20f
            }

            // Pie de página con créditos obligatorios
            y = 790f
            canvas.drawLine(40f, y - 10f, 555f, y - 10f, pTexto)
            canvas.drawText(
                "Aviso legal: Esta aplicación no tiene carácter legal y es de uso exclusivamente informativo y de visualización.",
                40f, y, pAviso
            )
            y += 14f
            canvas.drawText("Autor: Freddy Martinez Romero", 40f, y, pFirma)

            pdfDoc.finishPage(page)

            // Guardar en almacenamiento público de Descargas
            val nombreArchivo = "Catastro_${d.tipo.name}_${d.miPrinx}.pdf"
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val contentValues = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, nombreArchivo)
                        put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
                        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    }
                    val resolver = context.contentResolver
                    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, contentValues)
                    uri?.let {
                        resolver.openOutputStream(it)?.use { stream -> pdfDoc.writeTo(stream) }
                    }
                } else {
                    val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                    val outFile = File(downloadsDir, nombreArchivo)
                    FileOutputStream(outFile).use { stream -> pdfDoc.writeTo(stream) }
                }
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "Guardado en Descargas: $nombreArchivo", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "Error al generar PDF: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            } finally {
                pdfDoc.close()
            }
        }
    }
}
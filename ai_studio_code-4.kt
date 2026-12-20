package cu.catastro.offline

import android.graphics.Color
import android.graphics.PointF
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import cu.catastro.offline.data.ElementoDetalle
import cu.catastro.offline.data.TipoElemento
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression.get
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.sources.GeoJsonSource

class MainActivity : ComponentActivity() {

    private val viewModel: CatastroViewModel by viewModels()
    private var mapView: MapView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Inicializar MapLibre localmente
        MapLibre.getInstance(this)

        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    CatastroAppRoot(viewModel) { mv -> mapView = mv }
                }
            }
        }
    }

    override fun onStart() { super.onStart(); mapView?.onStart() }
    override fun onResume() { super.onResume(); mapView?.onResume() }
    override fun onPause() { mapView?.onPause(); super.onPause() }
    override fun onStop() { mapView?.onStop(); super.onStop() }
    override fun onLowMemory() { super.onLowMemory(); mapView?.onLowMemory() }
    override fun onDestroy() { mapView?.onDestroy(); super.onDestroy() }
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        mapView?.onSaveInstanceState(outState)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CatastroAppRoot(viewModel: CatastroViewModel, onMapInit: (MapView) -> Unit) {
    val dbCargada by viewModel.dbCargada.collectAsState()
    val cargando by viewModel.cargando.collectAsState()
    val detalle by viewModel.detalleSeleccionado.collectAsState()
    val resultados by viewModel.resultadosBusqueda.collectAsState()
    val modoMedicion by viewModel.modoMedicion.collectAsState()
    val distancia by viewModel.distanciaMedicion.collectAsState()
    val puntosMedicion by viewModel.puntosMedicion.collectAsState()

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.importarGeoPackage(it) }
    }

    if (!dbCargada) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (cargando) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(strokeWidth = 4.dp)
                    Spacer(modifier = Modifier.height(16.dp))
                    Text("Cargando y procesando capas territoriales...", style = MaterialTheme.typography.bodyMedium)
                }
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                    Icon(Icons.Default.Map, contentDescription = null, modifier = Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.height(16.dp))
                    Text("Sistema Catastral Offline", style = MaterialTheme.typography.headlineMedium)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Visualizador territorial municipal de solo lectura", style = MaterialTheme.typography.bodyMedium)
                    Spacer(modifier = Modifier.height(32.dp))
                    Button(
                        onClick = { filePicker.launch(arrayOf("*/*")) },
                        modifier = Modifier.fillMaxWidth().height(52.dp)
                    ) {
                        Text("Cargar Base de Datos (.gpkg)")
                    }
                }
            }
        }
    } else {
        var mapLibreMapRef by remember { mutableStateOf<MapLibreMap?>(null) }
        var mapStyleRef by remember { mutableStateOf<Style?>(null) }
        var searchInput by remember { mutableStateOf("") }
        var showLayersDialog by remember { mutableStateOf(false) }

        var visFincas by remember { mutableStateOf(true) }
        var visConst by remember { mutableStateOf(true) }
        var visSubp by remember { mutableStateOf(true) }
        var visLineas by remember { mutableStateOf(true) }

        Scaffold(
            topBar = {
                Column(modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(8.dp)) {
                    OutlinedTextField(
                        value = searchInput,
                        onValueChange = {
                            searchInput = it
                            viewModel.ejecutarBusqueda(it)
                        },
                        label = { Text("Buscar parcela, finca, dirección o manzana...") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        trailingIcon = {
                            if (searchInput.isNotEmpty()) {
                                IconButton(onClick = {
                                    searchInput = ""
                                    viewModel.limpiarBusqueda()
                                }) {
                                    Icon(Icons.Default.Close, contentDescription = null)
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (resultados.isNotEmpty()) {
                        Card(
                            modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp).padding(top = 4.dp),
                            elevation = CardDefaults.cardElevation(8.dp)
                        ) {
                            LazyColumn {
                                items(resultados) { res ->
                                    ListItem(
                                        headlineContent = { Text(res.textoPrincipal) },
                                        supportingContent = { Text(res.textoSecundario) },
                                        leadingContent = {
                                            Icon(
                                                if (res.tipo == TipoElemento.PARCELA) Icons.Default.CropSquare else Icons.Default.Landscape,
                                                contentDescription = null
                                            )
                                        },
                                        modifier = Modifier.clickable {
                                            mapLibreMapRef?.animateCamera(
                                                CameraUpdateFactory.newCameraPosition(
                                                    CameraPosition.Builder()
                                                        .target(LatLng(res.latitud, res.longitud))
                                                        .zoom(17.5)
                                                        .build()
                                                ),
                                                1200
                                            )
                                            viewModel.seleccionarElemento(res.id, res.tipo)
                                            searchInput = ""
                                            viewModel.limpiarBusqueda()
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            },
            floatingActionButton = {
                Column(horizontalAlignment = Alignment.End) {
                    // Botón Regla de Medición
                    FloatingActionButton(
                        onClick = { viewModel.toggleModoMedicion() },
                        containerColor = if (modoMedicion) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.padding(bottom = 12.dp)
                    ) {
                        Icon(
                            if (modoMedicion) Icons.Default.SquareFoot else Icons.Default.Straighten,
                            contentDescription = "Medición"
                        )
                    }

                    // Botón Capas
                    FloatingActionButton(
                        onClick = { showLayersDialog = true }
                    ) {
                        Icon(Icons.Default.Layers, contentDescription = "Capas")
                    }
                }
            }
        ) { padding ->
            Box(modifier = Modifier.fillMaxSize().padding(padding)) {

                // Contenedor del Mapa
                AndroidView(
                    factory = { ctx ->
                        MapView(ctx).apply {
                            onMapInit(this)
                            getMapAsync { map ->
                                mapLibreMapRef = map

                                val emptyStyleJson = """
                                {
                                  "version": 8,
                                  "sources": {},
                                  "layers": [
                                    {
                                      "id": "background-offline",
                                      "type": "background",
                                      "paint": {"background-color": "#E0E0E0"}
                                    }
                                  ]
                                }
                                """.trimIndent()

                                map.setStyle(Style.Builder().fromJson(emptyStyleJson)) { style ->
                                    mapStyleRef = style

                                    // 1. FINCAS (Base rural)
                                    style.addSource(GeoJsonSource("fincas-src", viewModel.capas.fincas))
                                    style.addLayer(
                                        FillLayer("fincas-fill", "fincas-src").withProperties(
                                            fillColor(Color.parseColor("#C8E6C9")),
                                            fillOpacity(0.35f)
                                        )
                                    )
                                    style.addLayer(
                                        LineLayer("fincas-line", "fincas-src").withProperties(
                                            lineColor(Color.parseColor("#388E3C")),
                                            lineWidth(1.2f)
                                        )
                                    )

                                    // 2. PARCELAS (Colores temáticos por tipo de uso con opacidad 40%)
                                    style.addSource(GeoJsonSource("parcelas-src", viewModel.capas.parcelas))
                                    style.addLayer(
                                        FillLayer("parcelas-fill", "parcelas-src").withProperties(
                                            fillColor(get("fill_color")),
                                            fillOpacity(0.40f)
                                        )
                                    )
                                    style.addLayer(
                                        LineLayer("parcelas-line", "parcelas-src").withProperties(
                                            lineColor(Color.parseColor("#424242")),
                                            lineWidth(1.0f)
                                        )
                                    )

                                    // 3. SUBPARCELAS
                                    style.addSource(GeoJsonSource("subparcelas-src", viewModel.capas.subparcelas))
                                    style.addLayer(
                                        LineLayer("subparcelas-line", "subparcelas-src").withProperties(
                                            lineColor(Color.parseColor("#0288D1")),
                                            lineWidth(1.4f)
                                        )
                                    )

                                    // 4. CONSTRUCCIONES (Gris pizarra opacidad 85%)
                                    style.addSource(GeoJsonSource("const-src", viewModel.capas.construcciones))
                                    style.addLayer(
                                        FillLayer("const-fill", "const-src").withProperties(
                                            fillColor(Color.parseColor("#78909C")),
                                            fillOpacity(0.85f)
                                        )
                                    )

                                    // 5. ACERAS Y LÍNEAS
                                    style.addSource(GeoJsonSource("lineas-src", viewModel.capas.lineas))
                                    style.addLayer(
                                        LineLayer("lineas-layer", "lineas-src").withProperties(
                                            lineColor(Color.parseColor("#FFA000")),
                                            lineWidth(1.1f)
                                        )
                                    )

                                    // 6. MEDICIÓN (Puntos y línea)
                                    val medicionSrc = GeoJsonSource("medicion-src")
                                    style.addSource(medicionSrc)
                                    style.addLayer(
                                        LineLayer("medicion-line", "medicion-src").withProperties(
                                            lineColor(Color.RED),
                                            lineWidth(2.5f)
                                        )
                                    )
                                    style.addLayer(
                                        CircleLayer("medicion-pts", "medicion-src").withProperties(
                                            circleColor(Color.RED),
                                            circleRadius(5f)
                                        )
                                    )

                                    // GESTIÓN DE CLICS
                                    map.addOnMapClickListener { point ->
                                        if (viewModel.modoMedicion.value) {
                                            viewModel.agregarPuntoMedicion(point)
                                            actualizarCapaMedicion(mapStyleRef, viewModel.puntosMedicion.value)
                                            return@addOnMapClickListener true
                                        }

                                        val screenPoint: PointF = map.projection.toScreenLocation(point)

                                        // Prioridad: Construcción > Subparcela > Parcela > Finca
                                        val constHits = map.queryRenderedFeatures(screenPoint, "const-fill")
                                        if (constHits.isNotEmpty()) {
                                            constHits[0].getStringProperty("id")?.let {
                                                viewModel.seleccionarElemento(it, TipoElemento.CONSTRUCCION)
                                                return@addOnMapClickListener true
                                            }
                                        }

                                        val subHits = map.queryRenderedFeatures(screenPoint, "subparcelas-line")
                                        if (subHits.isNotEmpty()) {
                                            subHits[0].getStringProperty("id")?.let {
                                                viewModel.seleccionarElemento(it, TipoElemento.SUBPARCELA)
                                                return@addOnMapClickListener true
                                            }
                                        }

                                        val parcHits = map.queryRenderedFeatures(screenPoint, "parcelas-fill")
                                        if (parcHits.isNotEmpty()) {
                                            parcHits[0].getStringProperty("id")?.let {
                                                viewModel.seleccionarElemento(it, TipoElemento.PARCELA)
                                                return@addOnMapClickListener true
                                            }
                                        }

                                        val fincaHits = map.queryRenderedFeatures(screenPoint, "fincas-fill")
                                        if (fincaHits.isNotEmpty()) {
                                            fincaHits[0].getStringProperty("id")?.let {
                                                viewModel.seleccionarElemento(it, TipoElemento.FINCA)
                                                return@addOnMapClickListener true
                                            }
                                        }

                                        true
                                    }
                                }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )

                // Panel flotante de información de medición
                if (modoMedicion) {
                    Card(
                        modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = "Distancia: ${formatearDistancia(distancia)}",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            TextButton(onClick = {
                                viewModel.limpiarMedicion()
                                actualizarCapaMedicion(mapStyleRef, emptyList())
                            }) {
                                Text("Reiniciar")
                            }
                        }
                    }
                }

                // Diálogo de Control de Capas
                if (showLayersDialog) {
                    AlertDialog(
                        onDismissRequest = { showLayersDialog = false },
                        title = { Text("Visibilidad de Capas") },
                        text = {
                            Column {
                                LayerToggleRow("Construcciones", visConst) {
                                    visConst = it
                                    mapStyleRef?.getLayer("const-fill")?.setProperties(
                                        visibility(if (it) Property.VISIBLE else Property.NONE)
                                    )
                                }
                                LayerToggleRow("Subparcelas", visSubp) {
                                    visSubp = it
                                    mapStyleRef?.getLayer("subparcelas-line")?.setProperties(
                                        visibility(if (it) Property.VISIBLE else Property.NONE)
                                    )
                                }
                                LayerToggleRow("Fincas (Rural)", visFincas) {
                                    visFincas = it
                                    mapStyleRef?.getLayer("fincas-fill")?.setProperties(
                                        visibility(if (it) Property.VISIBLE else Property.NONE)
                                    )
                                    mapStyleRef?.getLayer("fincas-line")?.setProperties(
                                        visibility(if (it) Property.VISIBLE else Property.NONE)
                                    )
                                }
                                LayerToggleRow("Aceras y Líneas", visLineas) {
                                    visLineas = it
                                    mapStyleRef?.getLayer("lineas-layer")?.setProperties(
                                        visibility(if (it) Property.VISIBLE else Property.NONE)
                                    )
                                }
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = { showLayersDialog = false }) { Text("Cerrar") }
                        }
                    )
                }

                // BottomSheet de Detalles
                detalle?.let { item ->
                    ModalDetalleCatastral(
                        detalle = item,
                        onDismiss = { viewModel.cerrarDetalle() },
                        onExportPdf = { ctx -> viewModel.exportarFichaPdf(ctx, item) }
                    )
                }
            }
        }
    }
}

private fun actualizarCapaMedicion(style: Style?, puntos: List<LatLng>) {
    val src = style?.getSourceAs<GeoJsonSource>("medicion-src") ?: return
    if (puntos.isEmpty()) {
        src.setGeoJson("""{"type":"FeatureCollection","features":[]}""")
        return
    }
    val coords = puntos.joinToString(",") { "[${it.longitude},${it.latitude}]" }
    val geoJson = """
    {
      "type": "FeatureCollection",
      "features": [
        {
          "type": "Feature",
          "geometry": {
            "type": "LineString",
            "coordinates": [$coords]
          }
        },
        {
          "type": "Feature",
          "geometry": {
            "type": "MultiPoint",
            "coordinates": [$coords]
          }
        }
      ]
    }
    """.trimIndent()
    src.setGeoJson(geoJson)
}

private fun formatearDistancia(metros: Double): String {
    return if (metros >= 1000) {
        String.format("%.2f km", metros / 1000)
    } else {
        String.format("%.1f m", metros)
    }
}

@Composable
fun LayerToggleRow(nombre: String, estado: Boolean, onToggle: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(nombre, style = MaterialTheme.typography.bodyLarge)
        Switch(checked = estado, onCheckedChange = onToggle)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModalDetalleCatastral(
    detalle: ElementoDetalle,
    onDismiss: () -> Unit,
    onExportPdf: (android.content.Context) -> Unit
) {
    val ctx = LocalContext.current
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                AssistChip(
                    onClick = {},
                    label = { Text(detalle.tipo.etiqueta) },
                    colors = AssistChipDefaults.assistChipColors(labelColor = MaterialTheme.colorScheme.primary)
                )
                Button(
                    onClick = { onExportPdf(ctx) },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Exportar PDF")
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text(detalle.titulo, style = MaterialTheme.typography.headlineSmall)
            Text(
                detalle.direccionOUbicacion,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text("Superficie Total", style = MaterialTheme.typography.labelMedium)
                    Text(detalle.areaTotal, style = MaterialTheme.typography.titleMedium)
                }
                if (detalle.areaConstruida.isNotBlank()) {
                    Column {
                        Text("Construido", style = MaterialTheme.typography.labelMedium)
                        Text(detalle.areaConstruida, style = MaterialTheme.typography.titleMedium)
                    }
                }
                if (detalle.tipoUso.isNotBlank()) {
                    Column {
                        Text("Uso", style = MaterialTheme.typography.labelMedium)
                        Text(detalle.tipoUso, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            Text("Derrotero y Linderos", style = MaterialTheme.typography.titleMedium)
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
            ) {
                Text(
                    text = detalle.derrotero,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(12.dp)
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Leyenda de Aviso Legal Obligatoria
            Surface(
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f),
                shape = MaterialTheme.shapes.extraSmall,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(8.dp)) {
                    Text(
                        text = "Aviso legal: Esta aplicación no tiene carácter legal y es de uso exclusivamente informativo y de visualización.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                    Text(
                        text = "Autor: Freddy Martinez Romero",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
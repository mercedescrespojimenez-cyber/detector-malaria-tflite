package es.us.mibsd.malaria;

import android.content.ClipData;
import android.content.ContentValues;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.view.DragEvent;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.card.MaterialCardView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.progressindicator.LinearProgressIndicator;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Pantalla única: el usuario elige una imagen de la galería o hace una foto,
 * y la app muestra la clase predicha y la probabilidad de cada clase.
 */
public class MainActivity extends AppCompatActivity {

    private ImageView ivImagen, ivImagenResultado;
    private LinearLayout llPantallaSeleccion, llPantallaResultado;
    private TextView tvClase, tvDetalle, tvAviso;
    private LinearLayout contenedorProbabilidades;

    private ClasificadorMalaria clasificador;
    /** La inferencia se hace en un hilo aparte para no bloquear la interfaz. */
    private final ExecutorService hilo = Executors.newSingleThreadExecutor();

    private Bitmap ultimoBitmapAnalizado = null;
    private Uri ultimoUriGuardado = null;
    private Uri ultimoUriSeleccionado = null;
    private boolean esDragAndDrop = false;
    private final Map<String, Uri> imagenesAnalizadasMap = new HashMap<>();
    private String hashActualProcesando = null;

    /** Comprueba si un Uri proviene de una carpeta restringida (Parasitada o No infectada). */
    private boolean esDeCarpetaRestringida(Uri uri) {
        if (uri == null) return false;
        String uriString = "";
        try {
            uriString = java.net.URLDecoder.decode(uri.toString(), java.nio.charset.StandardCharsets.UTF_8.name()).toLowerCase(java.util.Locale.ROOT);
        } catch (Exception e) {
            uriString = uri.toString().toLowerCase(java.util.Locale.ROOT);
        }
        String path = "";
        try {
            String[] proj = {MediaStore.Images.Media.DATA};
            try (android.database.Cursor cursor = getContentResolver().query(uri, proj, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    int colIdx = cursor.getColumnIndex(MediaStore.Images.Media.DATA);
                    if (colIdx != -1) {
                        String data = cursor.getString(colIdx);
                        if (data != null) {
                            path = data.toLowerCase(java.util.Locale.ROOT);
                        }
                    }
                }
            }
        } catch (Exception ignored) {}

        String combined = (uriString + " " + path);
        return combined.contains("parasitada") || 
               combined.contains("no infectada") || 
               combined.contains("no_infectada") || 
               combined.contains("no-infectada") ||
               combined.contains("no%20infectada");
    }

    /** Calcula el hash SHA-256 de un Bitmap para detectar si ya fue clasificado. */
    private String calcularHashBitmap(Bitmap bitmap) {
        try {
            ByteArrayOutputStream stream = new ByteArrayOutputStream();
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream);
            byte[] bytes = stream.toByteArray();
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(bytes);
            StringBuilder hexString = new StringBuilder();
            for (byte b : hash) {
                hexString.append(String.format("%02x", b));
            }
            return hexString.toString();
        } catch (Exception e) {
            return null;
        }
    }

    /** Selector de archivos / carpetas para navegar por el sistema de ficheros (Pictures, Downloads, etc.). */
    private final ActivityResultLauncher<Intent> elegirGaleriaExplorador =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                    Uri uri = result.getData().getData();
                    if (uri != null) {
                        try {
                            int flags = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
                            getContentResolver().takePersistableUriPermission(uri, flags);
                        } catch (Exception ignored) {}
                        clasificaUri(uri);
                    }
                }
            });

    /** Foto con la app de cámara; devuelve una miniatura, suficiente para un modelo de 224x224. */
    private final ActivityResultLauncher<Void> hacerFoto =
            registerForActivityResult(new ActivityResultContracts.TakePicturePreview(), foto -> {
                if (foto != null) {
                    ultimoBitmapAnalizado = foto;
                    clasificaBitmap(foto);
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        ivImagen = findViewById(R.id.ivImagen);
        ivImagenResultado = findViewById(R.id.ivImagenResultado);
        llPantallaSeleccion = findViewById(R.id.llPantallaSeleccion);
        llPantallaResultado = findViewById(R.id.llPantallaResultado);
        MaterialCardView cardImagen = findViewById(R.id.cardImagen);
        tvClase = findViewById(R.id.tvClase);
        tvDetalle = findViewById(R.id.tvDetalle);
        tvAviso = findViewById(R.id.tvAvisoModelo);
        contenedorProbabilidades = findViewById(R.id.contenedorProbabilidades);
        Button btnGaleria = findViewById(R.id.btnGaleria);
        Button btnCamara = findViewById(R.id.btnCamara);
        Button btnVolverArriba = findViewById(R.id.btnVolverArriba);
        Button btnVolverAbajo = findViewById(R.id.btnVolverAbajo);
        Button btnEliminarImagen = findViewById(R.id.btnEliminarImagen);

        btnGaleria.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("image/*");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            try {
                Uri picturesUri = android.provider.DocumentsContract.buildDocumentUri(
                        "com.android.externalstorage.documents", "primary:Pictures");
                intent.putExtra(android.provider.DocumentsContract.EXTRA_INITIAL_URI, picturesUri);
            } catch (Exception ignored) {}
            elegirGaleriaExplorador.launch(intent);
        });
        btnCamara.setOnClickListener(v -> hacerFoto.launch(null));
        btnVolverArriba.setOnClickListener(v -> reiniciarVista());
        btnVolverAbajo.setOnClickListener(v -> reiniciarVista());
        btnEliminarImagen.setOnClickListener(v -> eliminarImagenActual());

        aplicarEfectoHover(btnGaleria);
        aplicarEfectoHover(btnCamara);
        aplicarEfectoHover(btnVolverArriba);
        aplicarEfectoHover(btnVolverAbajo);
        aplicarEfectoHover(btnEliminarImagen);

        // Efecto visual y funcionalidad de arrastrar y soltar (Drag and Drop)
        cardImagen.setOnDragListener((v, event) -> {
            switch (event.getAction()) {
                case DragEvent.ACTION_DRAG_STARTED:
                    return true;
                case DragEvent.ACTION_DRAG_ENTERED:
                    cardImagen.setStrokeColor(getResources().getColor(R.color.caramelo, getTheme()));
                    cardImagen.setStrokeWidth(12);
                    cardImagen.animate().scaleX(1.03f).scaleY(1.03f).setDuration(150).start();
                    return true;
                case DragEvent.ACTION_DRAG_EXITED:
                case DragEvent.ACTION_DRAG_ENDED:
                    cardImagen.setStrokeColor(getResources().getColor(R.color.dorado, getTheme()));
                    cardImagen.setStrokeWidth((int) (1 * getResources().getDisplayMetrics().density));
                    cardImagen.animate().scaleX(1.0f).scaleY(1.0f).setDuration(150).start();
                    return true;
                case DragEvent.ACTION_DROP:
                    requestDragAndDropPermissions(event);
                    ClipData clipData = event.getClipData();
                    if (clipData != null && clipData.getItemCount() > 0) {
                        Uri uri = clipData.getItemAt(0).getUri();
                        if (uri != null) {
                            esDragAndDrop = true;
                            // Efecto de pulso al soltar
                            cardImagen.animate().scaleX(1.08f).scaleY(1.08f).setDuration(120)
                                    .withEndAction(() -> cardImagen.animate().scaleX(1.0f).scaleY(1.0f).setDuration(120).start())
                                    .start();
                            clasificaUri(uri);
                            return true;
                        }
                    }
                    return false;
                default:
                    return false;
            }
        });

        // Si falta el modelo en assets, se avisa en lugar de cerrar la app
        try {
            clasificador = new ClasificadorMalaria(this);
            tvAviso.setVisibility(View.GONE);
        } catch (IOException e) {
            tvAviso.setText(getString(R.string.error_modelo, e.getMessage()));
            tvAviso.setVisibility(View.VISIBLE);
            btnGaleria.setEnabled(false);
            btnCamara.setEnabled(false);
        }
    }

    /** Lee la imagen elegida y comprueba restricciones de carpeta y duplicados. */
    private void clasificaUri(Uri uri) {
        ultimoUriSeleccionado = uri;
        if (esDeCarpetaRestringida(uri)) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.acceso_restringido_titulo)
                    .setMessage(R.string.acceso_restringido_mensaje)
                    .setPositiveButton(R.string.aceptar, (dialog, which) -> dialog.dismiss())
                    .show();
            return;
        }

        try {
            byte[] imageBytes = null;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                if (in != null) {
                    ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                    int nRead;
                    byte[] data = new byte[16384];
                    while ((nRead = in.read(data, 0, data.length)) != -1) {
                        buffer.write(data, 0, nRead);
                    }
                    imageBytes = buffer.toByteArray();
                }
            }

            if (imageBytes == null || imageBytes.length == 0) {
                throw new IOException("No se pudo leer la imagen");
            }

            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashBytes = digest.digest(imageBytes);
            StringBuilder hexString = new StringBuilder();
            for (byte b : hashBytes) {
                hexString.append(String.format("%02x", b));
            }
            String hash = hexString.toString();

            if (imagenesAnalizadasMap.containsKey(hash)) {
                byte[] finalImageBytes = imageBytes;
                new MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.dialogo_reanalizar_titulo)
                        .setMessage(R.string.dialogo_reanalizar_mensaje)
                        .setPositiveButton(R.string.aceptar, (dialog, which) -> ejecutarClasificacionBytes(finalImageBytes, hash))
                        .setNegativeButton(R.string.cancelar, (dialog, which) -> dialog.dismiss())
                        .show();
            } else {
                ejecutarClasificacionBytes(imageBytes, hash);
            }

        } catch (Exception e) {
            llPantallaSeleccion.setVisibility(View.GONE);
            llPantallaResultado.setVisibility(View.VISIBLE);
            tvClase.setText(R.string.error_imagen);
            tvDetalle.setText(e.getMessage());
            contenedorProbabilidades.removeAllViews();
        }
    }

    private void ejecutarClasificacionBytes(byte[] imageBytes, String hash) {
        try {
            BitmapFactory.Options limites = new BitmapFactory.Options();
            limites.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.length, limites);

            BitmapFactory.Options opciones = new BitmapFactory.Options();
            opciones.inSampleSize = Preprocesado.factorSubmuestreo(limites.outWidth, limites.outHeight,
                    clasificador.getAncho());
            Bitmap imagen = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.length, opciones);

            if (imagen == null) throw new IOException("formato no reconocido");
            hashActualProcesando = hash;
            clasificaBitmapInterno(imagen);
        } catch (IOException | RuntimeException e) {
            llPantallaSeleccion.setVisibility(View.GONE);
            llPantallaResultado.setVisibility(View.VISIBLE);
            tvClase.setText(R.string.error_imagen);
            tvDetalle.setText(e.getMessage());
            contenedorProbabilidades.removeAllViews();
        }
    }

    private void clasificaBitmap(Bitmap imagen) {
        String hash = calcularHashBitmap(imagen);
        if (hash != null && imagenesAnalizadasMap.containsKey(hash)) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.dialogo_reanalizar_titulo)
                    .setMessage(R.string.dialogo_reanalizar_mensaje)
                    .setPositiveButton(R.string.aceptar, (dialog, which) -> {
                        hashActualProcesando = hash;
                        clasificaBitmapInterno(imagen);
                    })
                    .setNegativeButton(R.string.cancelar, (dialog, which) -> dialog.dismiss())
                    .show();
        } else {
            hashActualProcesando = hash;
            clasificaBitmapInterno(imagen);
        }
    }

    private void clasificaBitmapInterno(Bitmap imagen) {
        ultimoBitmapAnalizado = imagen;
        ivImagen.setImageBitmap(imagen);
        ivImagenResultado.setImageBitmap(imagen);
        llPantallaSeleccion.setVisibility(View.GONE);
        llPantallaResultado.setVisibility(View.VISIBLE);
        tvClase.setText(R.string.analizando);
        tvDetalle.setText("");
        contenedorProbabilidades.removeAllViews();
        hilo.execute(() -> {
            Resultado resultado = clasificador.clasifica(imagen);
            runOnUiThread(() -> muestraResultado(resultado));
        });
    }

    private void muestraResultado(Resultado r) {
        tvClase.setText(r.claseGanadora());
        tvDetalle.setText(getString(R.string.detalle_resultado,
                Math.round(r.confianza() * 100), r.milisegundos));

        Bitmap bitmapAGuardar = ultimoBitmapAnalizado;
        ultimoBitmapAnalizado = null;
        if (bitmapAGuardar != null) {
            hilo.execute(() -> guardarBitmapEnCarpetas(bitmapAGuardar, r.claseGanadora()));
        }

        // Una barra por clase con su probabilidad
        contenedorProbabilidades.removeAllViews();
        LayoutInflater inflador = LayoutInflater.from(this);
        for (int i = 0; i < r.etiquetas.size(); i++) {
            View fila = inflador.inflate(R.layout.item_probabilidad, contenedorProbabilidades, false);
            int porcentaje = Math.round(r.probabilidades[i] * 100);
            ((TextView) fila.findViewById(R.id.tvEtiqueta)).setText(r.etiquetas.get(i));
            ((TextView) fila.findViewById(R.id.tvPorcentaje)).setText(
                    String.format(Locale.getDefault(), "%d %%", porcentaje));
            ((LinearProgressIndicator) fila.findViewById(R.id.barra)).setProgressCompat(porcentaje, true);
            contenedorProbabilidades.addView(fila);
        }
    }

    /** Guarda cualquier imagen analizada en Pictures/[ClaseGanadora] (ej: Parasitada o No infectada). */
    private void guardarBitmapEnCarpetas(Bitmap bitmap, String claseGanadora) {
        try {
            if (hashActualProcesando != null && imagenesAnalizadasMap.containsKey(hashActualProcesando)) {
                Uri uriAnterior = imagenesAnalizadasMap.get(hashActualProcesando);
                if (uriAnterior != null) {
                    try {
                        getContentResolver().delete(uriAnterior, null, null);
                    } catch (Exception ignored) {}
                }
            }

            ContentValues values = new ContentValues();
            values.put(MediaStore.Images.Media.DISPLAY_NAME, "malaria_" + claseGanadora.toLowerCase(Locale.ROOT) + "_" + System.currentTimeMillis() + ".jpg");
            values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/" + claseGanadora);
                values.put(MediaStore.Images.Media.IS_PENDING, 1);
            }

            Uri uri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
            if (uri != null) {
                try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                    if (out != null) {
                        bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out);
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    values.clear();
                    values.put(MediaStore.Images.Media.IS_PENDING, 0);
                    getContentResolver().update(uri, values, null, null);
                }

                // Forzar escaneo de medios para indexado inmediato en el Photo Picker / Galería
                try {
                    String[] proj = {MediaStore.Images.Media.DATA};
                    try (android.database.Cursor cursor = getContentResolver().query(uri, proj, null, null, null)) {
                        if (cursor != null && cursor.moveToFirst()) {
                            int colIdx = cursor.getColumnIndex(MediaStore.Images.Media.DATA);
                            if (colIdx != -1) {
                                String filePath = cursor.getString(colIdx);
                                if (filePath != null) {
                                    android.media.MediaScannerConnection.scanFile(this, new String[]{filePath}, new String[]{"image/jpeg"}, null);
                                }
                            }
                        }
                    }
                } catch (Exception ignored) {}
                ultimoUriGuardado = uri;
                if (hashActualProcesando != null) {
                    imagenesAnalizadasMap.put(hashActualProcesando, uri);
                }
                if (esDragAndDrop) {
                    esDragAndDrop = false;
                    runOnUiThread(() -> new MaterialAlertDialogBuilder(this)
                            .setTitle(R.string.imagen_almacenada_galeria_titulo)
                            .setMessage(R.string.imagen_almacenada_galeria_mensaje)
                            .setPositiveButton(R.string.aceptar, (d, w) -> d.dismiss())
                    .show());
                } else {
                    String mensaje = "Imagen guardada en la Galería (Pictures/" + claseGanadora + ")";
                    runOnUiThread(() -> Toast.makeText(this, mensaje, Toast.LENGTH_LONG).show());
                }
            }
        } catch (Exception e) {
            // Ignorar
        }
    }

    private boolean eliminarPorRutaUri(Uri uri) {
        if (uri == null) return false;
        try {
            String filePath = null;
            String[] proj = {MediaStore.Images.Media.DATA};
            try (android.database.Cursor cursor = getContentResolver().query(uri, proj, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    int colIdx = cursor.getColumnIndex(MediaStore.Images.Media.DATA);
                    if (colIdx != -1) {
                        filePath = cursor.getString(colIdx);
                    }
                }
            }
            if (filePath == null && "file".equalsIgnoreCase(uri.getScheme())) {
                filePath = uri.getPath();
            }
            if (filePath != null) {
                java.io.File file = new java.io.File(filePath);
                if (file.exists()) {
                    boolean borrado = file.delete();
                    android.media.MediaScannerConnection.scanFile(this, new String[]{filePath}, null, null);
                    return borrado;
                }
            }
        } catch (Exception ignored) {}
        return false;
    }

    private void eliminarImagenActual() {
        if (ultimoUriGuardado != null) {
            try {
                getContentResolver().delete(ultimoUriGuardado, null, null);
            } catch (Exception ignored) {}
            eliminarPorRutaUri(ultimoUriGuardado);
            ultimoUriGuardado = null;
        }

        if (ultimoUriSeleccionado != null) {
            try {
                getContentResolver().delete(ultimoUriSeleccionado, null, null);
            } catch (Exception ignored) {}

            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
                    if (android.provider.DocumentsContract.isDocumentUri(this, ultimoUriSeleccionado)) {
                        android.provider.DocumentsContract.deleteDocument(getContentResolver(), ultimoUriSeleccionado);
                    }
                }
            } catch (Exception ignored) {}

            eliminarPorRutaUri(ultimoUriSeleccionado);
            ultimoUriSeleccionado = null;
        }

        if (hashActualProcesando != null) {
            imagenesAnalizadasMap.remove(hashActualProcesando);
        }

        Toast.makeText(this, R.string.imagen_eliminada, Toast.LENGTH_SHORT).show();
        reiniciarVista();
    }

    private void reiniciarVista() {
        llPantallaSeleccion.setVisibility(View.VISIBLE);
        llPantallaResultado.setVisibility(View.GONE);
        ivImagen.setImageDrawable(null);
        ivImagenResultado.setImageDrawable(null);
        ivImagen.setBackgroundResource(R.color.arena);
        ivImagenResultado.setBackgroundResource(R.color.arena);
        ultimoBitmapAnalizado = null;
        hashActualProcesando = null;
        ultimoUriGuardado = null;
        ultimoUriSeleccionado = null;
    }

    private void aplicarEfectoHover(View view) {
        view.setOnHoverListener((v, event) -> {
            switch (event.getAction()) {
                case MotionEvent.ACTION_HOVER_ENTER:
                    v.animate().scaleX(1.05f).scaleY(1.05f).setDuration(150).start();
                    v.setElevation(8f);
                    return true;
                case MotionEvent.ACTION_HOVER_EXIT:
                    v.animate().scaleX(1.0f).scaleY(1.0f).setDuration(150).start();
                    v.setElevation(0f);
                    return true;
                default:
                    return false;
            }
        });
    }

    @Override
    protected void onNewIntent(@NonNull Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        reiniciarVista();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        // El intérprete se cierra en el mismo hilo, después de cualquier clasificación pendiente
        if (clasificador != null) hilo.execute(clasificador::close);
        hilo.shutdown();
    }
}

package es.us.mibsd.malaria;

import android.content.ClipData;
import android.content.ContentValues;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.view.DragEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.card.MaterialCardView;
import com.google.android.material.progressindicator.LinearProgressIndicator;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Pantalla única: el usuario elige una imagen de la galería o hace una foto,
 * y la app muestra la clase predicha y la probabilidad de cada clase.
 */
public class MainActivity extends AppCompatActivity {

    private ImageView ivImagen;
    private TextView tvClase, tvDetalle, tvAviso;
    private LinearLayout contenedorProbabilidades;
    private View tarjetaResultado;

    private ClasificadorMalaria clasificador;
    /** La inferencia se hace en un hilo aparte para no bloquear la interfaz. */
    private final ExecutorService hilo = Executors.newSingleThreadExecutor();

    /** Selector de fotos del sistema (en versiones antiguas usa el selector de documentos). */
    private final ActivityResultLauncher<PickVisualMediaRequest> elegirImagen =
            registerForActivityResult(new ActivityResultContracts.PickVisualMedia(), uri -> {
                if (uri != null) {
                    clasificaUri(uri);
                    guardarUriEnGaleria(uri);
                }
            });

    /** Selector de archivo local (para subir desde almacenamiento local / explorador de archivos). */
    private final ActivityResultLauncher<String> elegirArchivoLocal =
            registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
                if (uri != null) {
                    clasificaUri(uri);
                    guardarUriEnGaleria(uri);
                    Toast.makeText(this, R.string.imagen_subida_guardada, Toast.LENGTH_SHORT).show();
                }
            });

    /** Foto con la app de cámara; devuelve una miniatura, suficiente para un modelo de 224x224. */
    private final ActivityResultLauncher<Void> hacerFoto =
            registerForActivityResult(new ActivityResultContracts.TakePicturePreview(), foto -> {
                if (foto != null) {
                    clasificaBitmap(foto);
                    guardarEnGaleria(foto);
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        ivImagen = findViewById(R.id.ivImagen);
        MaterialCardView cardImagen = findViewById(R.id.cardImagen);
        tvClase = findViewById(R.id.tvClase);
        tvDetalle = findViewById(R.id.tvDetalle);
        tvAviso = findViewById(R.id.tvAvisoModelo);
        contenedorProbabilidades = findViewById(R.id.contenedorProbabilidades);
        tarjetaResultado = findViewById(R.id.tarjetaResultado);
        Button btnGaleria = findViewById(R.id.btnGaleria);
        Button btnArchivo = findViewById(R.id.btnArchivo);
        Button btnCamara = findViewById(R.id.btnCamara);

        btnGaleria.setOnClickListener(v -> elegirImagen.launch(new PickVisualMediaRequest.Builder()
                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                .build()));
        btnArchivo.setOnClickListener(v -> elegirArchivoLocal.launch("image/*"));
        btnCamara.setOnClickListener(v -> hacerFoto.launch(null));

        // Efecto visual y funcionalidad de arrastrar y soltar (Drag and Drop)
        cardImagen.setOnDragListener((v, event) -> {
            switch (event.getAction()) {
                case DragEvent.ACTION_DRAG_STARTED:
                    return event.getClipDescription().hasMimeType("image/*") ||
                           event.getClipDescription().hasMimeType("text/uri-list");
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
                    ClipData clipData = event.getClipData();
                    if (clipData != null && clipData.getItemCount() > 0) {
                        Uri uri = clipData.getItemAt(0).getUri();
                        if (uri != null) {
                            clasificaUri(uri);
                            guardarUriEnGaleria(uri);
                            Toast.makeText(this, R.string.imagen_arrastrada_guardada, Toast.LENGTH_SHORT).show();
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
            btnArchivo.setEnabled(false);
            btnCamara.setEnabled(false);
        }
    }

    /** Lee la imagen elegida, reduciéndola si es muy grande para no agotar la memoria. */
    private void clasificaUri(Uri uri) {
        try {
            BitmapFactory.Options limites = new BitmapFactory.Options();
            limites.inJustDecodeBounds = true;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                BitmapFactory.decodeStream(in, null, limites);
            }
            BitmapFactory.Options opciones = new BitmapFactory.Options();
            opciones.inSampleSize = Preprocesado.factorSubmuestreo(limites.outWidth, limites.outHeight,
                    clasificador.getAncho());
            Bitmap imagen;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                imagen = BitmapFactory.decodeStream(in, null, opciones);
            }
            if (imagen == null) throw new IOException("formato no reconocido");
            clasificaBitmap(imagen);
        } catch (IOException | RuntimeException e) {
            tarjetaResultado.setVisibility(View.VISIBLE);
            tvClase.setText(R.string.error_imagen);
            tvDetalle.setText(e.getMessage());
            contenedorProbabilidades.removeAllViews();
        }
    }

    private void clasificaBitmap(Bitmap imagen) {
        ivImagen.setImageBitmap(imagen);
        tarjetaResultado.setVisibility(View.VISIBLE);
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

    /** Guarda un Bitmap en la galería pública del dispositivo (MediaStore). */
    private void guardarEnGaleria(Bitmap bitmap) {
        try {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Images.Media.DISPLAY_NAME, "malaria_" + System.currentTimeMillis() + ".jpg");
            values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/DetectorMalaria");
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
                runOnUiThread(() -> Toast.makeText(this, R.string.imagen_guardada, Toast.LENGTH_SHORT).show());
            }
        } catch (Exception e) {
            // Ignorar errores de almacenamiento
        }
    }

    /** Lee un Uri de origen y lo almacena en la galería. */
    private void guardarUriEnGaleria(Uri sourceUri) {
        hilo.execute(() -> {
            try {
                BitmapFactory.Options limites = new BitmapFactory.Options();
                limites.inJustDecodeBounds = true;
                try (InputStream in = getContentResolver().openInputStream(sourceUri)) {
                    BitmapFactory.decodeStream(in, null, limites);
                }
                BitmapFactory.Options opciones = new BitmapFactory.Options();
                opciones.inSampleSize = Preprocesado.factorSubmuestreo(limites.outWidth, limites.outHeight, 1024);
                Bitmap bitmap;
                try (InputStream in = getContentResolver().openInputStream(sourceUri)) {
                    bitmap = BitmapFactory.decodeStream(in, null, opciones);
                }
                if (bitmap != null) {
                    guardarEnGaleria(bitmap);
                }
            } catch (Exception e) {
                // Ignorar
            }
        });
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        // El intérprete se cierra en el mismo hilo, después de cualquier clasificación pendiente
        if (clasificador != null) hilo.execute(clasificador::close);
        hilo.shutdown();
    }
}

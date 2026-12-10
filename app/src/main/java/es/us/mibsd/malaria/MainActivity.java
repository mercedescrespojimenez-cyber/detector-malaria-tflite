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

    private ImageView ivImagen, ivImagenResultado;
    private LinearLayout llPantallaSeleccion, llPantallaResultado;
    private TextView tvClase, tvDetalle, tvAviso;
    private LinearLayout contenedorProbabilidades;

    private ClasificadorMalaria clasificador;
    /** La inferencia se hace en un hilo aparte para no bloquear la interfaz. */
    private final ExecutorService hilo = Executors.newSingleThreadExecutor();

    private Bitmap ultimoBitmapAnalizado = null;

    /** Selector de galería tradicional (permite navegar por álbumes y carpetas). */
    private final ActivityResultLauncher<Intent> elegirGaleriaTradicional =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                    Uri uri = result.getData().getData();
                    if (uri != null) {
                        try {
                            getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        } catch (Exception ignored) {}
                        clasificaUri(uri);
                    }
                }
            });

    /** Selector de archivo local usando el explorador de archivos (Downloads, etc.). */
    private final ActivityResultLauncher<Intent> elegirArchivoLocal =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                    Uri uri = result.getData().getData();
                    if (uri != null) {
                        try {
                            getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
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
        Button btnArchivo = findViewById(R.id.btnArchivo);
        Button btnCamara = findViewById(R.id.btnCamara);
        Button btnVolverArriba = findViewById(R.id.btnVolverArriba);
        Button btnVolverAbajo = findViewById(R.id.btnVolverAbajo);

        btnGaleria.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI);
            elegirGaleriaTradicional.launch(intent);
        });
        btnArchivo.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("image/*");
            // Sugerir la carpeta de Descargas como ubicación inicial si el sistema lo soporta
            try {
                Uri downloadsUri = android.provider.DocumentsContract.buildDocumentUri(
                        "com.android.externalstorage.documents", "primary:Download");
                intent.putExtra(android.provider.DocumentsContract.EXTRA_INITIAL_URI, downloadsUri);
            } catch (Exception ignored) {}
            elegirArchivoLocal.launch(intent);
        });
        btnCamara.setOnClickListener(v -> hacerFoto.launch(null));
        btnVolverArriba.setOnClickListener(v -> reiniciarVista());
        btnVolverAbajo.setOnClickListener(v -> reiniciarVista());

        aplicarEfectoHover(btnGaleria);
        aplicarEfectoHover(btnArchivo);
        aplicarEfectoHover(btnCamara);
        aplicarEfectoHover(btnVolverArriba);
        aplicarEfectoHover(btnVolverAbajo);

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
            ultimoBitmapAnalizado = imagen;
            clasificaBitmap(imagen);
        } catch (IOException | RuntimeException e) {
            llPantallaSeleccion.setVisibility(View.GONE);
            llPantallaResultado.setVisibility(View.VISIBLE);
            tvClase.setText(R.string.error_imagen);
            tvDetalle.setText(e.getMessage());
            contenedorProbabilidades.removeAllViews();
        }
    }

    private void clasificaBitmap(Bitmap imagen) {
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

        if (ultimoBitmapAnalizado != null) {
            guardarBitmapEnUploads(ultimoBitmapAnalizado, r.claseGanadora());
            ultimoBitmapAnalizado = null;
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

    /** Guarda cualquier imagen analizada en Pictures/Uploads/[ClaseGanadora] (ej: Parasitada o No infectada). */
    private void guardarBitmapEnUploads(Bitmap bitmap, String claseGanadora) {
        try {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Images.Media.DISPLAY_NAME, "malaria_" + claseGanadora.toLowerCase(Locale.ROOT) + "_" + System.currentTimeMillis() + ".jpg");
            values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Uploads/" + claseGanadora);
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
                runOnUiThread(() -> Toast.makeText(this, "Guardado en Pictures/Uploads/" + claseGanadora, Toast.LENGTH_SHORT).show());
            }
        } catch (Exception e) {
            // Ignorar
        }
    }

    private void reiniciarVista() {
        llPantallaSeleccion.setVisibility(View.VISIBLE);
        llPantallaResultado.setVisibility(View.GONE);
        ivImagen.setImageDrawable(null);
        ivImagenResultado.setImageDrawable(null);
        ivImagen.setBackgroundResource(R.color.arena);
        ivImagenResultado.setBackgroundResource(R.color.arena);
        ultimoBitmapAnalizado = null;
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

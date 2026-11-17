package es.us.mibsd.malaria;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.progressindicator.LinearProgressIndicator;

import java.io.IOException;
import java.io.InputStream;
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
                if (uri != null) clasificaUri(uri);
            });

    /** Foto con la app de cámara; devuelve una miniatura, suficiente para un modelo de 224x224. */
    private final ActivityResultLauncher<Void> hacerFoto =
            registerForActivityResult(new ActivityResultContracts.TakePicturePreview(), foto -> {
                if (foto != null) clasificaBitmap(foto);
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        ivImagen = findViewById(R.id.ivImagen);
        tvClase = findViewById(R.id.tvClase);
        tvDetalle = findViewById(R.id.tvDetalle);
        tvAviso = findViewById(R.id.tvAvisoModelo);
        contenedorProbabilidades = findViewById(R.id.contenedorProbabilidades);
        tarjetaResultado = findViewById(R.id.tarjetaResultado);
        Button btnGaleria = findViewById(R.id.btnGaleria);
        Button btnCamara = findViewById(R.id.btnCamara);

        btnGaleria.setOnClickListener(v -> elegirImagen.launch(new PickVisualMediaRequest.Builder()
                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                .build()));
        btnCamara.setOnClickListener(v -> hacerFoto.launch(null));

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

    @Override
    protected void onDestroy() {
        super.onDestroy();
        // El intérprete se cierra en el mismo hilo, después de cualquier clasificación pendiente
        if (clasificador != null) hilo.execute(clasificador::close);
        hilo.shutdown();
    }
}

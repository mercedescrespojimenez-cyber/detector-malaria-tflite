package es.us.mibsd.malaria;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.os.SystemClock;

import org.tensorflow.lite.Interpreter;

import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Carga el modelo TFLite y las etiquetas desde assets y clasifica imágenes.
 * Toda la inferencia se hace en el dispositivo: la imagen no sale del móvil (privacidad, apartado 6.1).
 */
final class ClasificadorMalaria implements AutoCloseable {

    static final String MODELO = "modelo_malaria.tflite";
    static final String ETIQUETAS = "labels.txt";

    private final Interpreter interprete;
    private final List<String> etiquetas;
    private final int ancho, alto;

    ClasificadorMalaria(Context contexto) throws IOException {
        Interpreter.Options opciones = new Interpreter.Options();
        opciones.setNumThreads(2);
        interprete = new Interpreter(cargaModelo(contexto), opciones);

        // El tamaño de entrada se lee del propio modelo: [1, alto, ancho, 3]
        int[] forma = interprete.getInputTensor(0).shape();
        alto = forma[1];
        ancho = forma[2];

        etiquetas = cargaEtiquetas(contexto);
        int salidas = interprete.getOutputTensor(0).shape()[1];
        if (salidas != etiquetas.size()) {
            interprete.close();
            throw new IOException("El modelo tiene " + salidas + " salidas y labels.txt "
                    + etiquetas.size() + " etiquetas");
        }
    }

    /** Mapea el modelo en memoria sin copiarlo (por eso no se comprime en el APK). */
    private static MappedByteBuffer cargaModelo(Context contexto) throws IOException {
        try (AssetFileDescriptor fd = contexto.getAssets().openFd(MODELO);
             FileInputStream flujo = new FileInputStream(fd.getFileDescriptor());
             FileChannel canal = flujo.getChannel()) {
            return canal.map(FileChannel.MapMode.READ_ONLY, fd.getStartOffset(), fd.getDeclaredLength());
        }
    }

    private static List<String> cargaEtiquetas(Context contexto) throws IOException {
        List<String> lista = new ArrayList<>();
        try (BufferedReader lector = new BufferedReader(new InputStreamReader(
                contexto.getAssets().open(ETIQUETAS), StandardCharsets.UTF_8))) {
            String linea;
            while ((linea = lector.readLine()) != null) {
                if (!linea.trim().isEmpty()) lista.add(linea.trim());
            }
        }
        return lista;
    }

    int getAncho() {
        return ancho;
    }

    int getAlto() {
        return alto;
    }

    /** Redimensiona a 224x224 (bilineal, como tf.image.resize en el entrenamiento) y ejecuta el modelo. */
    Resultado clasifica(Bitmap imagen) {
        Bitmap escalada = Bitmap.createScaledBitmap(imagen, ancho, alto, true);
        int[] pixeles = new int[ancho * alto];
        escalada.getPixels(pixeles, 0, ancho, 0, 0, ancho, alto);

        float[][] salida = new float[1][etiquetas.size()];
        long inicio = SystemClock.uptimeMillis();
        interprete.run(Preprocesado.aEntrada(pixeles, ancho, alto), salida);
        long duracion = SystemClock.uptimeMillis() - inicio;
        return new Resultado(etiquetas, salida[0], duracion);
    }

    @Override
    public void close() {
        interprete.close();
    }
}

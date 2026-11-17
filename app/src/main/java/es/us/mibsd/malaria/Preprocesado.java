package es.us.mibsd.malaria;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Convierte los píxeles de una imagen en la entrada del modelo.
 * No depende de Android, así que se prueba con tests unitarios (PreprocesadoTest).
 *
 * El modelo espera un tensor float32 [1, alto, ancho, 3] con los valores RGB en 0-255:
 * la normalización a [-1, 1] la hace la capa Rescaling dentro del propio modelo,
 * igual que en el entrenamiento, para que no haya diferencias entre Colab y el móvil.
 */
final class Preprocesado {

    private Preprocesado() {
    }

    /** @param pixeles colores en formato ARGB de Android (Bitmap.getPixels), fila a fila */
    static ByteBuffer aEntrada(int[] pixeles, int ancho, int alto) {
        if (pixeles.length != ancho * alto) {
            throw new IllegalArgumentException("Se esperaban " + ancho * alto + " píxeles");
        }
        ByteBuffer entrada = ByteBuffer.allocateDirect(4 * ancho * alto * 3).order(ByteOrder.nativeOrder());
        for (int p : pixeles) {
            entrada.putFloat((p >> 16) & 0xFF);   // R
            entrada.putFloat((p >> 8) & 0xFF);    // G
            entrada.putFloat(p & 0xFF);           // B
        }
        entrada.rewind();
        return entrada;
    }

    /**
     * Factor de submuestreo para leer imágenes grandes sin agotar la memoria:
     * la mayor potencia de 2 que deja la imagen por encima del tamaño mínimo pedido.
     */
    static int factorSubmuestreo(int ancho, int alto, int minimo) {
        int factor = 1;
        while (ancho / (factor * 2) >= minimo && alto / (factor * 2) >= minimo) {
            factor *= 2;
        }
        return factor;
    }
}

package es.us.mibsd.malaria;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.util.Arrays;

/** Pruebas de la conversión de píxeles a la entrada del modelo y del resultado. */
public class PreprocesadoTest {

    @Test
    public void separaCanalesRgbSinNormalizar() {
        // Dos píxeles ARGB: rojo puro y un gris (10, 20, 30)
        int[] pixeles = {0xFFFF0000, 0xFF0A141E};
        ByteBuffer entrada = Preprocesado.aEntrada(pixeles, 2, 1);
        float[] valores = new float[6];
        entrada.asFloatBuffer().get(valores);
        // Valores 0-255: la normalización la hace el modelo (capa Rescaling)
        assertEquals("[255.0, 0.0, 0.0, 10.0, 20.0, 30.0]", Arrays.toString(valores));
        assertEquals(4 * 2 * 3, entrada.capacity());
    }

    @Test(expected = IllegalArgumentException.class)
    public void rechazaTamanoIncorrecto() {
        Preprocesado.aEntrada(new int[3], 2, 2);
    }

    @Test
    public void submuestreo() {
        assertEquals(1, Preprocesado.factorSubmuestreo(130, 140, 224));   // imagen pequeña: sin reducir
        assertEquals(1, Preprocesado.factorSubmuestreo(400, 400, 224));   // 200 < 224: no se puede dividir
        assertEquals(8, Preprocesado.factorSubmuestreo(4000, 3000, 224)); // 4000/8=500, 3000/8=375
    }

    @Test
    public void claseGanadora() {
        Resultado r = new Resultado(Arrays.asList("Parasitada", "No infectada"), new float[]{0.2f, 0.8f}, 15);
        assertEquals("No infectada", r.claseGanadora());
        assertEquals(0.8f, r.confianza(), 1e-6);
    }

    @Test(expected = IllegalArgumentException.class)
    public void etiquetasYSalidasDebenCoincidir() {
        new Resultado(Arrays.asList("A"), new float[]{0.5f, 0.5f}, 1);
    }
}

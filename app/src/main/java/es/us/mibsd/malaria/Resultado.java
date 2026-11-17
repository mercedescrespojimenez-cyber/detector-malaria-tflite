package es.us.mibsd.malaria;

import java.util.List;

/** Resultado de clasificar una imagen: probabilidad de cada clase y tiempo de inferencia. */
final class Resultado {

    final List<String> etiquetas;
    final float[] probabilidades;
    final long milisegundos;

    Resultado(List<String> etiquetas, float[] probabilidades, long milisegundos) {
        if (etiquetas.size() != probabilidades.length) {
            throw new IllegalArgumentException("Hay " + etiquetas.size() + " etiquetas y "
                    + probabilidades.length + " salidas del modelo");
        }
        this.etiquetas = etiquetas;
        this.probabilidades = probabilidades;
        this.milisegundos = milisegundos;
    }

    /** Posición de la clase con mayor probabilidad. */
    int indiceGanador() {
        int mejor = 0;
        for (int i = 1; i < probabilidades.length; i++) {
            if (probabilidades[i] > probabilidades[mejor]) mejor = i;
        }
        return mejor;
    }

    String claseGanadora() {
        return etiquetas.get(indiceGanador());
    }

    float confianza() {
        return probabilidades[indiceGanador()];
    }
}

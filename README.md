# Detector de malaria con TensorFlow Lite

App Android que clasifica imágenes de células de frotis de sangre en **parasitada** o **no infectada** por *Plasmodium*. Usa un modelo de deep learning que se ejecuta en el propio móvil.

Es el trabajo final del Tema 6 de *Aplicaciones para Sistemas de Información Sanitaria y Dispositivos Móviles* (Máster en Ingeniería Biomédica y Salud Digital, Universidad de Sevilla).

Autora: Mercedes Crespo.

> Demostración académica. **No apta para uso clínico.**

## Cómo está hecho

1. **Datos.**
   - Dataset [`malaria`](https://www.tensorflow.org/datasets/catalog/malaria) de TensorFlow Datasets: 27 558 imágenes de células segmentadas de frotis finos, la mitad parasitadas, procedentes de la National Library of Medicine (NIH) de EE. UU. (Rajaraman et al., 2018).
   - Se usa un subconjunto de 6000 imágenes: 4000 de entrenamiento, 1000 de validación y 1000 de test.
2. **Modelo** (cuaderno `colab/Malaria_TFLite_Mercedes_Crespo.ipynb`):
   - Transfer learning sobre MobileNetV2 preentrenada en ImageNet.
   - Fase 1: base congelada y nueva capa de salida con softmax.
   - Fase 2: ajuste fino de las últimas 30 capas.
3. **Exportación.** El modelo se convierte a TensorFlow Lite (LiteRT) con cuantización a float16 (unos 4,5 MB). El cuaderno comprueba que el `.tflite` clasifica igual que el modelo de Keras.
4. **App** (Java):
   - El usuario elige una imagen de la galería o hace una foto.
   - La imagen se redimensiona a 224×224 y el intérprete de TFLite devuelve la probabilidad de cada clase.
   - La imagen no sale del dispositivo.

## Cómo ejecutarlo

1. **Entrenar el modelo.** Abre el cuaderno en Google Colab, elige un entorno con GPU y pulsa *Ejecutar todas*. Se descargan `modelo_malaria.tflite`, `labels.txt` y `muestras.zip`.
2. **Añadir el modelo a la app.** Copia `modelo_malaria.tflite` y `labels.txt` en `app/src/main/assets/`.
3. **Ejecutar la app.** Abre el proyecto en Android Studio y lánzala en un emulador o en un móvil.
4. **Probarla.** Pasa a la galería las imágenes de `muestras.zip`, que son imágenes de test que el modelo no vio al entrenar; en el emulador basta con arrastrarlas a su ventana.

## Problemas conocidos

- **Error «Didn't find op for builtin opcode»:** el intérprete es más antiguo que el conversor. Sustituye la dependencia `org.tensorflow:tensorflow-lite` por la versión más reciente de `com.google.ai.edge.litert:litert`.

## Referencias

- Rajaraman, S., Antani, S. K., Poostchi, M., Silamut, K., Hossain, M. A., Maude, R. J., Jaeger, S., & Thoma, G. R. (2018). Pre-trained convolutional neural networks as feature extractors toward improved malaria parasite detection in thin blood smear images. *PeerJ, 6*, e4568.
- Sandler, M., Howard, A., Zhu, M., Zhmoginov, A., & Chen, L.-C. (2018). MobileNetV2: Inverted residuals and linear bottlenecks. *CVPR 2018*.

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
4. **App** (Java, Android Studio). El modelo y las etiquetas ya están incluidos en `app/src/main/assets/`.

## Funcionalidades de la app

- **Dos pantallas:** una de selección de imagen y otra de resultado, con botones para volver a la selección o analizar otra imagen.
- **Origen de la imagen:**
   - el explorador de archivos (botón *Galería*);
   - la cámara del sistema;
   - arrastrar y soltar una imagen sobre el recuadro de la imagen.
- **Resultado:** clase predicha, confianza, probabilidad de cada clase con una barra y tiempo de inferencia en el dispositivo.
- **Organización de resultados:** cada imagen analizada se guarda en la galería, en `Pictures/Parasitada` o `Pictures/No infectada` según la clase predicha. El botón *Eliminar imagen* borra esa copia.
- **Control de duplicados:** la app calcula el hash SHA-256 de cada imagen. Si ya se ha analizado en la sesión actual, pide confirmación antes de repetir el análisis y sustituye la copia guardada.
- **Restricción de carpetas:** no admite imágenes de las carpetas de resultados (`Parasitada` y `No infectada`), para no volver a clasificar resultados de la propia app.
- **Privacidad:** la clasificación se ejecuta en el propio dispositivo; la imagen no se envía a ningún servidor.

## Cómo ejecutarlo

1. **Ejecutar la app.** Abre el proyecto en Android Studio y lánzala en un emulador o en un móvil con Android 10 o superior.
2. **Probarla.** Pasa al dispositivo las imágenes de `muestras.zip`, que son imágenes de test que el modelo no vio al entrenar. En el emulador basta con arrastrarlas a su ventana; se guardan en la carpeta *Download*.
3. **Reentrenar el modelo (opcional).** Abre el cuaderno en Google Colab, elige un entorno con GPU y pulsa *Ejecutar todas*. Sustituye `modelo_malaria.tflite` y `labels.txt` en `app/src/main/assets/` por los que descarga el cuaderno.

## Problemas conocidos

- **Error «Didn't find op for builtin opcode»:** el intérprete es más antiguo que el conversor. Sustituye la dependencia `org.tensorflow:tensorflow-lite` por la versión más reciente de `com.google.ai.edge.litert:litert`.

## Referencias

- Rajaraman, S., Antani, S. K., Poostchi, M., Silamut, K., Hossain, M. A., Maude, R. J., Jaeger, S., & Thoma, G. R. (2018). Pre-trained convolutional neural networks as feature extractors toward improved malaria parasite detection in thin blood smear images. *PeerJ, 6*, e4568.
- Sandler, M., Howard, A., Zhu, M., Zhmoginov, A., & Chen, L.-C. (2018). MobileNetV2: Inverted residuals and linear bottlenecks. *CVPR 2018*.

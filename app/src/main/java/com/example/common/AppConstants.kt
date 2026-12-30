package com.example.common

object AppConstants {
    const val APP_NAME = "SwapMe"
    const val APP_TAGLINE = "Swap Faces. Stay Creative."
    const val APP_VERSION = "1.0"
    const val MAX_SUPPORTED_ONNX_OPSET = 21

    const val MODEL_MANIFEST_ASSET_PATH = "models/model_manifest.json"
    const val INTERNAL_MODELS_DIR = "models"
    const val TEMP_CACHE_SUBDIR = "swapme_tmp"
    const val LOCAL_RESULTS_DIR = "swapme_results"
    const val GALLERY_RELATIVE_PATH = "Pictures/SwapMe"

    const val MODEL_ID_DETECTOR = "face_detector"
    const val MODEL_ID_LANDMARKER = "face_landmarker"
    const val MODEL_ID_RECOGNIZER = "face_recognizer"
    const val MODEL_ID_EMBEDDING_CONVERTER = "embedding_converter"
    const val MODEL_ID_SWAPPER = "face_swapper"
    const val MODEL_ID_RESTORER = "face_restorer"

    /** Absolute safe maximum image side allowed before rejecting as IMAGE_TOO_LARGE */
    const val MAX_SAFE_IMAGE_DIMENSION = 8192

    /** Safe working dimension when user opts into memory-safe decoding */
    const val DEFAULT_SAFE_DECODE_DIMENSION = 2048

    /** Standard ArcFace 112x112 v2 canonical 5-point landmarks (InsightFace / arcface_w600k_r50) */
    val ARCFACE_REFERENCE_112: List<Pair<Float, Float>> = listOf(
        38.2946f to 51.6963f, // left eye
        73.5318f to 51.5014f, // right eye
        56.0252f to 71.7366f, // nose tip
        41.5493f to 92.3655f, // left mouth corner
        70.7299f to 92.2041f, // right mouth corner
    )

    /** Official FaceFusion normalized template `arcface_112_v1` (digunakan oleh GHOST 3 256) */
    val ARCFACE_112_V1_TEMPLATE: List<Pair<Float, Float>> = listOf(
        0.35473214f to 0.45658929f, // left eye
        0.64526786f to 0.45658929f, // right eye
        0.50000000f to 0.61154464f, // nose tip
        0.37913393f to 0.77687500f, // left mouth corner
        0.62086607f to 0.77687500f, // right mouth corner
    )

    /** Official FaceFusion normalized template `arcface_112_v2` (digunakan oleh ArcFace w600k_r50) */
    val ARCFACE_112_V2_TEMPLATE: List<Pair<Float, Float>> = listOf(
        0.34191607f to 0.46157411f, // left eye
        0.65653393f to 0.45983393f, // right eye
        0.50022500f to 0.64050536f, // nose tip
        0.37097589f to 0.82469196f, // left mouth corner
        0.63151696f to 0.82325089f, // right mouth corner
    )
}

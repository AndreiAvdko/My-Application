import numpy as np
import cv2
import json

# ============================================================
# ============ РЕДАКТИРУЕМЫЕ ПАРАМЕТРЫ =======================
# ============================================================
LAB_SPEC_THRESH    = 245
SPEC_DILATE_KSIZE  = 7
SPEC_OPEN_KSIZE    = 3
INPAINT_RADIUS     = 5
SPEC_PROTECT_S_MIN = 25


def process_frame(java_bytes, width, height, row_stride):
    """
    Основная функция для автоматического режима (пока не используется).
    Возвращает список прямоугольников бликов.
    """
    try:
        bgr = decode_frame(java_bytes, width, height, row_stride)
        if bgr is None:
            return []

        # Матирование глянца
        lab0 = cv2.cvtColor(bgr, cv2.COLOR_BGR2LAB)
        L0 = lab0[:, :, 0]
        hsv0 = cv2.cvtColor(bgr, cv2.COLOR_BGR2HSV)

        spec_mask = (L0 > LAB_SPEC_THRESH).astype(np.uint8) * 255
        spec_mask[hsv0[:, :, 1] > SPEC_PROTECT_S_MIN] = 0

        spec_mask = cv2.dilate(
            spec_mask,
            np.ones((SPEC_DILATE_KSIZE, SPEC_DILATE_KSIZE), np.uint8)
        )
        spec_mask = cv2.morphologyEx(
            spec_mask, cv2.MORPH_OPEN,
            np.ones((SPEC_OPEN_KSIZE, SPEC_OPEN_KSIZE), np.uint8)
        )

        cnts, _ = cv2.findContours(
            spec_mask, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE
        )
        defects = []
        for c in cnts:
            x, y, w, h = cv2.boundingRect(c)
            cx = x + w / 2.0
            cy = y + h / 2.0
            r = max(w, h) / 2.0
            if r > 2:
                defects.append((float(cx), float(cy), float(r)))

        return defects
    except Exception as e:
        return []


# ============================================================
# ============ ДЕКОДИРОВАНИЕ КАДРА ===========================
# ============================================================
def decode_frame(java_bytes, width, height, row_stride):
    """Декодирует ByteArray (RGBA) в BGR-изображение."""
    try:
        frame_array = np.asarray(java_bytes, dtype=np.uint8)
        expected_bytes = height * row_stride
        if len(frame_array) > expected_bytes:
            frame_array = frame_array[:expected_bytes]

        raw_image = frame_array.reshape((height, row_stride // 4, 4))
        if (row_stride // 4) > width:
            image = raw_image[:, :width, :]
        else:
            image = raw_image

        return cv2.cvtColor(image, cv2.COLOR_RGBA2BGR)
    except Exception:
        return None


# ============================================================
# ============ ФИЛЬТРЫ ======================================
# ============================================================
def filter_glove(bgr, params=None):
    params = params or {}
    h_min = int(params.get("h_min", 100))
    h_max = int(params.get("h_max", 130))
    s_min = int(params.get("s_min", 80))
    v_min = int(params.get("v_min", 50))
    min_area = int(params.get("min_area", 100))

    hsv = cv2.cvtColor(bgr, cv2.COLOR_BGR2HSV)
    lower = np.array([h_min, s_min, v_min])
    upper = np.array([h_max, 255, 255])
    mask = cv2.inRange(hsv, lower, upper)

    cnts, _ = cv2.findContours(mask, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)
    regions = []
    for c in cnts:
        area = cv2.contourArea(c)
        if area < min_area:
            continue
        x, y, w, h = cv2.boundingRect(c)
        cx = x + w / 2.0
        cy = y + h / 2.0
        r = max(w, h) / 2.0
        regions.append((float(cx), float(cy), float(r)))

    return {
        "found": len(regions) > 0,
        "count": len(regions),
        "regions": regions,
    }


# ============================================================
# ============ РЕЕСТР ФИЛЬТРОВ ===============================
# ============================================================
FILTER_REGISTRY = [
    {
        "id": "glove",
        "number": 1,
        "name": "Перчатки",
        "func": filter_glove,
        "params": {
                    "h_min": 100,
                    "h_max": 130,
                    "s_min": 80,
                    "v_min": 50,
                    "min_area": 100,
        },
    },
    # Сюда будем добавлять новые фильтры:
    # {"id": "metal", "number": 2, "name": "Металл", "func": filter_metal, "params": {}},
]


def get_filter_registry():
    """Возвращает список фильтров с метаданными (id, number, name)."""
    return [
        {"id": f["id"], "number": f["number"], "name": f["name"]}
        for f in FILTER_REGISTRY
    ]

def get_filter_params(filter_id):
    for f in FILTER_REGISTRY:
        if f["id"] == filter_id:
            return f.get("params", {})
    return {}


def process_filters(java_bytes, width, height, row_stride, filter_ids_json, params_json="{}"):
    bgr = decode_frame(java_bytes, width, height, row_stride)
    if bgr is None:
        return []

    try:
        filter_ids = json.loads(filter_ids_json)
        all_params = json.loads(params_json)
    except Exception:
        return []

    results = []
    for f in FILTER_REGISTRY:
        if f["id"] not in filter_ids:
            continue
        try:
            # Параметры: по умолчанию из реестра, переопределённые из Kotlin
            params = dict(f.get("params", {}))
            params.update(all_params.get(f["id"], {}))
            result = f["func"](bgr, params)
            results.append({
                "id": f["id"],
                "number": f["number"],
                "found": result["found"],
                "count": result["count"],
                "regions": result["regions"],
            })
        except Exception as e:
            results.append({
                "id": f["id"],
                "number": f["number"],
                "found": False,
                "count": 0,
                "regions": [],
                "error": str(e),
            })
    return results
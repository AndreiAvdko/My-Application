import numpy as np
import cv2
import json


# ============================================================
# ============ ПАРАМЕТРЫ ПО УМОЛЧАНИЮ ========================
# ============================================================
DEFAULT_PARAMS = {
    # Шаг 0: матирование
    "LAB_SPEC_THRESH": 230,
    "SPEC_DILATE_KSIZE": 9,
    "SPEC_OPEN_KSIZE": 3,
    "INPAINT_RADIUS": 7,
    # Шаг 1: ROI
    "ROI_CLOSE_KSIZE": 15,
    "ROI_OPEN_KSIZE": 15,
    "ROI_FILL_KSIZE": 25,
    "ROI_ERODE_FRAC": 0.03,
    "SAUSAGE_MIN_AREA_FRAC": 0.01,
    "ROI_HOLE_CLOSE_KSIZE": 51,
    # Шаг 2: включения
    "INC_H_MIN": 85,
    "INC_H_MAX": 140,
    "INC_S_MIN": 70,
    "INC_V_MIN": 30,
    "INC_OPEN_KSIZE": 3,
    "INC_CLOSE_KSIZE": 5,
    # Шаг 3: контуры
    "MIN_AREA_FRAC": 0.0005,
    "MEAN_V_MIN": 30,
    "MEAN_S_MAX": 255,
    "ASPECT_MAX": 4.0,
    "EXTENT_MIN": 0.35,
    "SOLIDITY_MIN": 0.55,
    "REQUIRE_CENTER_IN_ROI": 1,
    "CIRCLE_RADIUS_FRAC": 0.035,
}


def decode_frame(java_bytes, width, height, row_stride):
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
# ============ ШАГИ ОБРАБОТКИ ================================
# ============================================================
def step0_inpaint(bgr, params):
    """Матирование глянца. Возвращает (img_no_gloss, spec_mask)."""
    # cv2.setNumThreads(0)
    # lab = cv2.cvtColor(bgr, cv2.COLOR_BGR2LAB)
    # L = lab[:, :, 0]

    # spec_mask = (L > params["LAB_SPEC_THRESH"]).astype(np.uint8) * 255
    # k_dil = np.ones((params["SPEC_DILATE_KSIZE"], params["SPEC_DILATE_KSIZE"]), np.uint8)
    # spec_mask = cv2.dilate(spec_mask, k_dil, iterations=1)
    # k_open = np.ones((params["SPEC_OPEN_KSIZE"], params["SPEC_OPEN_KSIZE"]), np.uint8)
    # spec_mask = cv2.morphologyEx(spec_mask, cv2.MORPH_OPEN, k_open)

    # img_no_gloss = cv2.inpaint(
    #     bgr, spec_mask,
    #     inpaintRadius=params["INPAINT_RADIUS"],
    #     flags=cv2.INPAINT_TELEA
    # )
    # return img_no_gloss, spec_mask
    return bgr, np.zeros(bgr.shape[:2], dtype=np.uint8)

def fill_holes(mask, ksize):
    """Заполняет внутренние дырки в бинарной маске (uint8 0/255)."""
    h, w = mask.shape
    flood = mask.copy()
    ff_mask = np.zeros((h + 2, w + 2), np.uint8)
    if flood[0, 0] == 0:
        cv2.floodFill(flood, ff_mask, (0, 0), 255)
    holes = cv2.bitwise_not(flood)
    filled = cv2.bitwise_or(mask, holes)
    filled = cv2.morphologyEx(filled, cv2.MORPH_CLOSE,
                              np.ones((ksize, ksize), np.uint8))
    return filled


def step1_roi(bgr, params):
    """ROI колбасы: все батоны + заполнение внутренних дырок."""
    H, W = bgr.shape[:2]
    hsv = cv2.cvtColor(bgr, cv2.COLOR_BGR2HSV)

    red_lower1 = np.array([0, 80, 40])
    red_upper1 = np.array([12, 255, 255])
    red_lower2 = np.array([165, 80, 40])
    red_upper2 = np.array([180, 255, 255])

    red_mask = cv2.inRange(hsv, red_lower1, red_upper1) | \
               cv2.inRange(hsv, red_lower2, red_upper2)

    k_close = np.ones((params["ROI_CLOSE_KSIZE"], params["ROI_CLOSE_KSIZE"]), np.uint8)
    k_open = np.ones((params["ROI_OPEN_KSIZE"], params["ROI_OPEN_KSIZE"]), np.uint8)
    red_mask = cv2.morphologyEx(red_mask, cv2.MORPH_CLOSE, k_close)
    red_mask = cv2.morphologyEx(red_mask, cv2.MORPH_OPEN, k_open)

    cnts, _ = cv2.findContours(red_mask, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)
    if not cnts:
        return np.zeros_like(red_mask)

    # Все батоны, а не только самый большой
    min_sausage_area = params["SAUSAGE_MIN_AREA_FRAC"] * H * W
    sausages = [c for c in cnts if cv2.contourArea(c) >= min_sausage_area]
    if not sausages:
        sausages = [max(cnts, key=cv2.contourArea)]

    sausage_union = np.zeros_like(red_mask)
    for c in sausages:
        cv2.drawContours(sausage_union, [c], -1, 255, thickness=cv2.FILLED)
    k_fill = np.ones((params["ROI_FILL_KSIZE"], params["ROI_FILL_KSIZE"]), np.uint8)
    sausage_union = cv2.morphologyEx(sausage_union, cv2.MORPH_CLOSE, k_fill)

    # Заполняем внутренние дырки (надписи, этикетки)
    sausage_filled = fill_holes(sausage_union, params["ROI_HOLE_CLOSE_KSIZE"])

    erode_px = max(1, int(min(H, W) * params["ROI_ERODE_FRAC"]))
    sausage_inner = cv2.erode(sausage_filled, np.ones((erode_px, erode_px), np.uint8))
    return sausage_inner


def step2_inclusions(bgr, sausage_inner, params):
    """Маска включений (синие). Возвращает inclusions (маска)."""
    hsv = cv2.cvtColor(bgr, cv2.COLOR_BGR2HSV)
    lower = np.array([params["INC_H_MIN"], params["INC_S_MIN"], params["INC_V_MIN"]])
    upper = np.array([params["INC_H_MAX"], 255, 255])
    blue_mask = cv2.inRange(hsv, lower, upper)

    inclusions = cv2.bitwise_and(blue_mask, sausage_inner)

    k_open = np.ones((params["INC_OPEN_KSIZE"], params["INC_OPEN_KSIZE"]), np.uint8)
    k_close = np.ones((params["INC_CLOSE_KSIZE"], params["INC_CLOSE_KSIZE"]), np.uint8)
    inclusions = cv2.morphologyEx(inclusions, cv2.MORPH_OPEN, k_open)
    inclusions = cv2.morphologyEx(inclusions, cv2.MORPH_CLOSE, k_close)
    return inclusions


def step3_contours(inclusions, bgr, sausage_inner, params):
    """Фильтр контуров. Возвращает список регионов [(cx, cy, r), ...]."""
    H, W = bgr.shape[:2]
    cnts, _ = cv2.findContours(inclusions, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)
    min_area = (min(H, W) * params["MIN_AREA_FRAC"]) ** 2
    circle_radius = max(10, int(min(H, W) * params["CIRCLE_RADIUS_FRAC"]))

    regions = []
    for c in cnts:
        area = cv2.contourArea(c)
        if area < min_area:
            continue
        x, y, w, h = cv2.boundingRect(c)
        aspect = max(w, h) / (min(w, h) + 1e-6)
        if aspect > params["ASPECT_MAX"]:
            continue
        extent = area / (w * h + 1e-6)
        if extent < params["EXTENT_MIN"]:
            continue
        hull = cv2.convexHull(c)
        hull_area = cv2.contourArea(hull)
        solidity = area / (hull_area + 1e-6)
        if solidity < params["SOLIDITY_MIN"]:
            continue

        cx, cy = x + w // 2, y + h // 2
        if params["REQUIRE_CENTER_IN_ROI"]:
            if not (0 <= cx < W and 0 <= cy < H) or sausage_inner[cy, cx] == 0:
                continue

        regions.append((float(cx), float(cy), float(circle_radius)))

    return regions


# ============================================================
# ============ ОБЩИЙ КОНВЕЙЕР ДЛЯ ОТЛАДКИ ====================
# ============================================================
def process_debug_step(java_bytes, width, height, row_stride, step_index, params_json):
    """
    Выполняет один шаг конвейера и возвращает изображение (BGR или маску) в виде bytes.
    step_index: 0 = оригинал, 1 = inpaint, 2 = ROI, 3 = inclusions, 4 = result.
    Возвращает (bgr_bytes, w, h, is_mask) — но Chaquopy умеет возвращать только PyObject,
    поэтому вернём список [bytes, w, h, is_mask] или просто None при ошибке.
    """
    try:
        params = dict(DEFAULT_PARAMS)
        try:
            user_params = json.loads(params_json)
            params.update(user_params)
        except Exception:
            pass

        bgr = decode_frame(java_bytes, width, height, row_stride)
        if bgr is None:
            return None

        if step_index == 0:
            out_bgr = bgr
        elif step_index == 1:
            out_bgr, _ = step0_inpaint(bgr, params)
        elif step_index == 2:
            img_no_gloss, _ = step0_inpaint(bgr, params)
            roi = step1_roi(img_no_gloss, params)
            print(f"[vision_engine] step2 roi: nonzero={np.count_nonzero(roi)}, shape={roi.shape}")
            out_bgr = bgr.copy()
            out_bgr[roi == 0] = (out_bgr[roi == 0] * 0.25).astype(np.uint8)
        elif step_index == 3:
            img_no_gloss, _ = step0_inpaint(bgr, params)
            roi = step1_roi(img_no_gloss, params)
            inc = step2_inclusions(img_no_gloss, roi, params)
            out_bgr = cv2.cvtColor(inc, cv2.COLOR_GRAY2BGR)
        elif step_index == 4:
            img_no_gloss, _ = step0_inpaint(bgr, params)
            roi = step1_roi(img_no_gloss, params)
            inc = step2_inclusions(img_no_gloss, roi, params)
            regions = step3_contours(inc, img_no_gloss, roi, params)
            out_bgr = img_no_gloss.copy()
            for (cx, cy, r) in regions:
                cv2.circle(out_bgr, (int(cx), int(cy)), int(r), (0, 255, 0), 9)
        else:
            out_bgr = bgr

        # Конвертируем BGR в RGBA для передачи в Kotlin
        out_rgba = cv2.cvtColor(out_bgr, cv2.COLOR_BGR2RGBA)
        return out_rgba.tobytes()
    except Exception as e:
        print(f"[vision_engine] process_debug_step error: {e}")
        return None


# ============================================================
# ============ РЕЕСТР ФИЛЬТРОВ (существующий) ================
# ============================================================
def filter_glove(bgr, params=None):
    params = params or {}
    full_params = dict(DEFAULT_PARAMS)
    full_params.update(params)

    img_no_gloss, _ = step0_inpaint(bgr, full_params)
    roi = step1_roi(img_no_gloss, full_params)
    inc = step2_inclusions(img_no_gloss, roi, full_params)
    regions = step3_contours(inc, img_no_gloss, roi, full_params)

    return {
        "found": len(regions) > 0,
        "count": len(regions),
        "regions": regions,
    }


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
]


def get_filter_registry():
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
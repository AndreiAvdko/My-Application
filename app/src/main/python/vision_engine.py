# import numpy as np
# import cv2
#
# def process_frame(java_bytes, width, height, row_stride):
#     try:
#         # java_bytes — это jarray(jbyte), поддерживает буферный протокол
#         # np.asarray напрямую создаёт представление, без копирования
#         frame_array = np.asarray(java_bytes, dtype=np.uint8)
#
#         expected_bytes = height * row_stride
#         if len(frame_array) > expected_bytes:
#             frame_array = frame_array[:expected_bytes]
#
#         raw_image = frame_array.reshape((height, row_stride // 4, 4))
#
#         if (row_stride // 4) > width:
#             image = raw_image[:, :width, :]
#         else:
#             image = raw_image
#
#         bgr = cv2.cvtColor(image, cv2.COLOR_RGBA2BGR)
#         gray = cv2.cvtColor(bgr, cv2.COLOR_BGR2GRAY)
#         mean_v = float(np.mean(gray))
#
#         return f"mean={mean_v:.1f} shape={bgr.shape}"
#     except Exception as e:
#         return f"ERROR: {e}"

# Пока для теста возвращайте фиктивный список дефектов (например, круг в центре кадра),
# чтобы убедиться, что отрисовка работает:

import numpy as np
import cv2

def process_frame(java_bytes, width, height, row_stride):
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

        bgr = cv2.cvtColor(image, cv2.COLOR_RGBA2BGR)

        # --- ЗАГЛУШКА: возвращаем круг в центре кадра ---
        # Формат: список кортежей [(cx, cy, radius), ...]
        defects = [(width / 2, height / 2, 50)]
        return defects
    except Exception as e:
        return []
"""Reconstrucción vectorial de las dos referencias JPEG; sin fondo ni cuadros."""
import hashlib
import json
import argparse
from pathlib import Path
from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
# Contornos normalizados y simplificados a tamaño de selector. La composición
# conserva las seis personas y corazón, y persona enferma/virus/mayor/mano.
FAMILY = """
M179 65 C167 54 151 44 153 31 C155 17 173 15 181 28 C189 14 206 18 207 32 C208 45 190 57 179 65 Z
M34 103 C26 84 36 74 48 73 C63 68 78 80 78 95 L76 108
M36 99 C35 113 43 129 54 130 C66 130 74 115 74 101 C66 96 61 101 54 100 C47 97 40 95 36 99 Z
M43 128 L43 140 Q54 152 65 140 L65 128
M42 140 C22 143 12 153 12 169 L12 184 Q12 190 19 190 L54 190 M68 140 L82 145 M31 170 L31 190
M93 98 C81 69 92 46 118 44 C134 43 146 50 151 57 C170 58 173 80 165 98
M94 91 C95 79 104 76 114 80 C127 86 138 76 149 82 C159 90 161 109 153 124 C145 141 122 145 107 134 C98 126 93 110 94 91 Z
M106 134 L106 148 Q124 166 148 148 L148 135
M106 148 C87 151 67 155 65 172 L65 202 Q65 209 73 209 L99 209 M149 148 C169 151 184 155 187 172 L187 201 M88 187 L88 208
M177 138 C165 120 166 89 182 77 C199 62 223 69 239 84 C253 99 256 128 249 143 L251 157 C247 168 236 172 229 165
M185 108 C198 105 206 98 210 90 C219 100 228 106 239 108 L239 130 C239 145 229 156 214 157 C199 157 187 146 186 132 Z
M197 154 L197 166 M231 153 L231 166
M197 166 C181 166 167 170 162 183 M231 166 C251 170 269 173 274 189 L274 205 Q274 212 267 212 L228 212 M251 193 L251 211
M264 88 C263 75 270 70 277 70 C287 70 292 78 290 89
M261 111 C254 95 261 84 275 83 C291 83 302 97 296 114 M265 104 C272 105 277 99 278 94 C283 101 288 104 293 105 L293 121 C290 134 269 136 266 122 Z
M270 133 L270 144 Q280 152 288 143 L288 132
M288 144 C301 147 308 156 308 171 L308 186 Q308 192 300 192 L278 192 M291 173 L291 192
M101 175 C94 157 104 146 119 147 C136 146 148 157 144 174
M103 167 C109 161 116 171 124 168 C134 162 141 167 141 179 C140 193 132 202 121 202 C110 202 102 190 103 167 Z
M111 201 L111 210 Q122 219 133 210 L133 201
M111 210 C96 213 92 220 92 233 L92 239 L151 239 L151 232 C151 219 143 213 133 211 M106 228 L106 239 M138 228 L138 239
M171 185 C163 168 173 155 192 155 C211 155 222 170 215 186 L219 196 C216 204 209 206 206 201
M175 181 C184 178 189 174 192 170 C196 176 202 179 211 181 L211 190 C210 202 201 208 192 208 C183 208 175 200 175 190 Z
M182 206 L182 214 M203 206 L203 214
M182 214 C169 216 164 225 164 237 L164 241 L224 241 L224 236 C224 222 217 216 203 214 M176 230 L176 241 M212 230 L212 241
"""
USER = """
M92 111 C85 91 78 75 68 65 C91 39 124 20 154 28 C171 31 180 40 184 45 C211 47 222 69 223 91 C224 112 215 129 208 134
M93 104 C98 84 110 78 132 78 C154 78 171 74 183 64 C187 84 203 96 207 113 L205 143 C201 165 185 178 163 179 C140 179 118 165 112 145 L111 119 C106 113 99 108 93 104 Z
M130 172 L130 184 Q149 206 174 184 L174 174
M129 184 C108 185 80 189 67 201 C60 208 58 221 58 239 L139 239 M174 184 C186 185 196 188 203 193 M87 222 L87 239
M75 113 A21 21 0 1 1 33 113 A21 21 0 1 1 75 113 Z
M54 82 L54 94 M54 132 L54 143 M23 113 L35 113 M73 113 L85 113 M32 91 L41 100 M68 128 L77 137 M32 135 L41 127 M69 99 L77 91
M46 108 A3 3 0 1 1 40 108 A3 3 0 1 1 46 108 Z M62 116 A4 4 0 1 1 54 116 A4 4 0 1 1 62 116 Z M53 126 A2 2 0 1 1 49 126 A2 2 0 1 1 53 126 Z
M260 51 A12 15 0 1 1 236 51 A12 15 0 1 1 260 51 Z
M236 76 C225 79 224 90 224 103 L224 127 C224 135 235 135 235 127 L235 101 L235 154 Q235 164 242 164 Q250 164 250 155 L250 132 M250 155 C250 166 265 166 265 154 L265 103 L280 122 C286 129 294 121 288 115 L267 86 C261 78 255 75 250 75
M289 161 L289 126 C289 117 278 117 278 125
M183 203 C199 184 213 185 226 188 L257 188 C273 188 274 199 263 202 L244 202 M269 195 L299 175 C311 168 319 181 309 191 L276 220 C264 230 246 233 231 233 L215 233 L203 241
M165 211 L183 195 L208 226 L190 242 Z
"""

def generate(source_dir: Path):
    output = ROOT / "app/src/main/res/drawable"
    preview = ROOT / "app/build/profile-assets"
    preview.mkdir(parents=True, exist_ok=True)
    report = {}
    for name, path, source in [
        ("profile_user", USER, "Gemini_Generated_Image_cij2utcij2utcij2.jpg"),
        ("profile_caregiver", FAMILY, "Gemini_Generated_Image_piy7szpiy7szpiy7.jpg"),
    ]:
        data = " ".join(path.split())
        layers = [("#1565D8", "0.18", "11"), ("#2E9BFF", "0.85", "7"), ("#61DFFF", "1", "4")]
        paths = "\n".join(f'    <path android:fillColor="@android:color/transparent" android:strokeColor="{color}" android:strokeAlpha="{alpha}" android:strokeWidth="{width}" android:strokeLineCap="round" android:strokeLineJoin="round" android:pathData="{data}" />' for color, alpha, width in layers)
        (output / f"{name}.xml").write_text('<?xml version="1.0" encoding="utf-8"?>\n<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="80dp" android:height="64dp" android:viewportWidth="320" android:viewportHeight="256">\n' + paths + '\n</vector>\n', encoding="utf-8")
        svg_paths = "\n".join(f'<path d="{data}" fill="none" stroke="{color}" stroke-opacity="{alpha}" stroke-width="{width}" stroke-linecap="round" stroke-linejoin="round"/>' for color, alpha, width in layers)
        (preview / f"{name}.svg").write_text(f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 320 256">{svg_paths}</svg>', encoding="utf-8")
        original = source_dir / source
        with Image.open(original) as im:
            report[name] = {"original": source, "original_format": im.format, "original_mode": im.mode,
                "original_size": im.size, "original_sha256": hashlib.sha256(original.read_bytes()).hexdigest(),
                "derived": f"app/src/main/res/drawable/{name}.xml", "viewport": [320, 256],
                "background": "Ninguno: contornos vectoriales, sin píxeles JPEG ni cuadros"}
    (ROOT / "design/profile_assets.json").write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(report, ensure_ascii=False, indent=2))

if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", required=True, type=Path, help="Carpeta que contiene ambos JPEG originales")
    generate(parser.parse_args().source)

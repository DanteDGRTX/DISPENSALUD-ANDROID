---
name: "Dispensalud Dark M3"
description: "Sistema de diseño Material 3 en modo oscuro para control inteligente de dispensadores médicos y cuidado de adultos mayores."
---

## Overview

Dispensalud es una aplicación médica y tecnológica de alta fidelidad orientada a familiares, cuidadores y enfermeras para la gestión de adherencia farmacológica con el dispensador inteligente PillBox Pro. La interfaz combina la solidez y confiabilidad médica con la estética tecnológica premium: una atmósfera oscura profunda con superficies de tarjeta refinadas, bordes sutiles y acentos azul neón brillante que guían la atención con máxima claridad, reduciendo la carga cognitiva en momentos críticos.

- **Estilo:** Dark Tech Health / Material 3 Dark.
- **Público:** Familiares y cuidadores responsables del bienestar de adultos mayores. Requiere legibilidad sobresaliente, números y horarios destacados (12:00, 3/5 dosis) y estados de salud inequívocos (Tomada, Tarde, Omitida).
- **Personalidad:** Confiable, profesional, moderna, empática y de alta precisión.

## Colors

Paleta oscura médica con superficies de varias profundidades, acentos en azul cian/eléctrico y estados semánticos claros:

- **Primary:** Azul brillante #2E9BFF para botones destacados, chips activos, barras de progreso y acentos visuales clave.
- **Deep Blue:** #1565D8 para botones principales, contenedores interactivos y estados pulsados.
- **Background:** #0B0E14 con degradado suave hacia #141922.
- **Surface:** #171C26 para tarjetas con borde #232A36.
- **Device Body:** #E6E9EE para detalles claros y emulación del dispensador PillBox Pro.
- **Semánticos:** Verde esmeralda #3DDC97 para dosis tomada / al día; ámbar cálido #FFB547 para tarde o advertencia / stock bajo; carmesí suave #FF5C5C para dosis omitida o error de conexión.

```yaml
colors:
  primary: "#2E9BFF"
  on-primary: "#0B0E14"
  primary-container: "#1565D8"
  on-primary-container: "#FFFFFF"
  surface: "#171C26"
  on-surface: "#FFFFFF"
  surface-variant: "#1E2532"
  on-surface-variant: "#A9B3C1"
  background: "#0B0E14"
  on-background: "#FFFFFF"
  outline: "#232A36"
  outline-variant: "#2E3748"
  device-body: "#E6E9EE"
  success: "#3DDC97"
  on-success: "#0B0E14"
  success-container: "#143324"
  on-success-container: "#3DDC97"
  warning: "#FFB547"
  on-warning: "#0B0E14"
  warning-container: "#3A2B12"
  on-warning-container: "#FFB547"
  error: "#FF5C5C"
  on-error: "#0B0E14"
  error-container: "#3D1717"
  on-error-container: "#FF5C5C"
```

## Typography

Utiliza **Plus Jakarta Sans** para titulares, cifras de dosis y textos de interfaz, ofreciendo máxima nitidez y una geometría limpia para adultos mayores y cuidadores.

```yaml
typography:
  display-lg:
    fontFamily: "Plus Jakarta Sans"
    fontSize: 48px
    fontWeight: 700
    lineHeight: 56px
    letterSpacing: -0.5px
  display-lg-mobile:
    fontFamily: "Plus Jakarta Sans"
    fontSize: 32px
    fontWeight: 700
    lineHeight: 40px
    letterSpacing: -0.25px
  headline-lg:
    fontFamily: "Plus Jakarta Sans"
    fontSize: 36px
    fontWeight: 700
    lineHeight: 44px
    letterSpacing: -0.25px
  headline-lg-mobile:
    fontFamily: "Plus Jakarta Sans"
    fontSize: 28px
    fontWeight: 700
    lineHeight: 36px
    letterSpacing: -0.2px
  headline-md:
    fontFamily: "Plus Jakarta Sans"
    fontSize: 24px
    fontWeight: 700
    lineHeight: 32px
    letterSpacing: 0px
  headline-sm:
    fontFamily: "Plus Jakarta Sans"
    fontSize: 20px
    fontWeight: 600
    lineHeight: 28px
    letterSpacing: 0px
  title-lg:
    fontFamily: "Plus Jakarta Sans"
    fontSize: 18px
    fontWeight: 600
    lineHeight: 26px
    letterSpacing: 0px
  title-md:
    fontFamily: "Plus Jakarta Sans"
    fontSize: 16px
    fontWeight: 600
    lineHeight: 24px
    letterSpacing: 0.1px
  body-lg:
    fontFamily: "Plus Jakarta Sans"
    fontSize: 16px
    fontWeight: 400
    lineHeight: 24px
    letterSpacing: 0.15px
  body-md:
    fontFamily: "Plus Jakarta Sans"
    fontSize: 14px
    fontWeight: 400
    lineHeight: 20px
    letterSpacing: 0.25px
  body-sm:
    fontFamily: "Plus Jakarta Sans"
    fontSize: 12px
    fontWeight: 400
    lineHeight: 16px
    letterSpacing: 0.4px
  label-lg:
    fontFamily: "Plus Jakarta Sans"
    fontSize: 14px
    fontWeight: 600
    lineHeight: 20px
    letterSpacing: 0.1px
  label-md:
    fontFamily: "Plus Jakarta Sans"
    fontSize: 12px
    fontWeight: 600
    lineHeight: 16px
    letterSpacing: 0.5px
  label-sm:
    fontFamily: "Plus Jakarta Sans"
    fontSize: 11px
    fontWeight: 500
    lineHeight: 14px
    letterSpacing: 0.5px
```

## Layout & Spacing

Estructura móvil vertical Android con barra de estado clásica de 44px (icono batería, wifi, hora 9:41), barra superior con logo Dispensalud / Tecsup y barra de navegación inferior de 4 destinos (Inicio, Pacientes, Historial, Alertas) con elevación tonal y radio de 24px en selector activo.

```yaml
spacing:
  xs: 4px
  sm: 8px
  md: 12px
  lg: 16px
  xl: 20px
  xxl: 24px
  xxxl: 32px
  section: 24px
  page-margin: 16px
```

## Elevation & Depth

- **Tarjetas:** Fondo #171C26 con borde fino de 1px en #232A36.
- **Brillo neón sutil:** `box-shadow: 0 0 20px -5px rgba(46, 155, 255, 0.15)` en tarjetas activas o destacadas (ej. próxima dosis, dispensador PillBox Pro).
- **Separación visual:** Espacios generosos y bordes de 1px que enmarcan cada sección sin sobrecargar de sombras oscuras.

## Shapes

- Esquinas redondeadas de tarjetas: 20px (`rounded-2xl` o `rounded-[20px]`).
- Botones de acción principal: esquinas altamente redondeadas (`rounded-full` o `rounded-xl`).
- Chips y filtros: `rounded-full` o `rounded-xl`.
- Círculos de íconos: `rounded-full` con borde de 1.5px y fondo translúcido.

```yaml
rounded:
  sm: 6px
  md: 10px
  lg: 14px
  xl: 18px
  "2xl": 20px
  full: 9999px
```

## Motion & Micro-interaction

- Transiciones fluidas en cambios de pestaña y selección de rol: 150ms ease-out.
- Pulso de escaneo de cámara y progreso de análisis IA con gradiente azul radiante.

```yaml
motion:
  state-change:
    duration: 150ms
    delay: 0ms
    timingFunction: ease-out
  surface-enter:
    duration: 250ms
    delay: 0ms
    timingFunction: cubic-bezier(0.2, 0, 0, 1)
```

## Voice & Content Strategy

- Lenguaje empático, directo y sereno en español.
- Foco en la tranquilidad del cuidador y la seguridad del adulto mayor.
- Datos médicos estructurados con claridad: dosis, frecuencia, número de compartimento en el rotor y porcentaje de adherencia.
- Acciones claras con verbos: "Ingresar", "Agregar tratamiento", "Confirmar y guardar", "Reintentar".

## Components

Component implementations live as individual HTML sticker sheet files in
`components/`. Each file contains the canonical, styled HTML components with
`<!-- COMPONENT: name -->` comment markers. Read each file before use.

- **Badge** → `@components/badge.html`: `badge-numeric`, `badge-dot`
- **Button** → `@components/button.html`: `button-primary`, `button-icon`, `button-with-icon`
- **Card** → `@components/card.html`: `card-elevated`, `card-action`, `card-interactive`, `card-interactive-2`
- **Input Field** → `@components/input-field.html`: `input-field-text`, `input-field-icon`

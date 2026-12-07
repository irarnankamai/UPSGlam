
import csv
import json
import math
import re
from pathlib import Path
from uuid import UUID

import numpy as np
import matplotlib

matplotlib.use("Agg")

import matplotlib.pyplot as plt


# ============================================================
# CONFIGURACION GENERAL
# ============================================================

ROOT = Path("/evidencias")
JTL = ROOT / "jtl"
METRICS = ROOT / "metricas"
OUTPUT = ROOT / "consolidado"
CHARTS = ROOT / "graficas"

REFERENCE_SHA256 = (
    "80ff02d6f2d3d09d5cda7ba82d081b53"
    "d3b5a62abe6d90b027935a81e24ee296"
)

SCENARIOS = [
    ("PILOT", 1, 1, 1, 0),
    ("E0_WARMUP", 1, 3, 3, 0),
    ("E1_LOW", 1, 10, 10, 0),
    ("E2_MODERATE", 2, 20, 20, 0),
    ("E3_HIGH", 4, 40, 19, 21),
    ("E4_STRESS", 8, 80, 17, 63),
    ("E5_RECOVERY", 1, 5, 5, 0),
    ("E6_REPEAT", 2, 20, 20, 0),
]

MAIN_SCENARIOS = [
    "E1_LOW",
    "E2_MODERATE",
    "E3_HIGH",
    "E4_STRESS",
    "E5_RECOVERY",
    "E6_REPEAT",
]

LATENCY_FIELDS = {
    "flujo_completo": "elapsed",
    "kernel_cuda": "kernel_ms",
    "procesamiento_python": "processing_ms",
    "http_procesamiento": "process_http_ms",
    "http_descarga": "download_http_ms",
}

OUTPUT.mkdir(parents=True, exist_ok=True)
CHARTS.mkdir(parents=True, exist_ok=True)


# ============================================================
# FUNCIONES AUXILIARES
# ============================================================

def require(condition, message):
    if not condition:
        raise ValueError(message)


def read_csv(path):
    require(path.is_file(), f"Archivo inexistente: {path}")

    with path.open(
        "r", encoding="utf-8-sig", newline=""
    ) as file:
        return list(csv.DictReader(file))


def write_csv(path, rows):
    require(bool(rows), f"No existen datos para {path.name}")

    with path.open(
        "w", encoding="utf-8", newline=""
    ) as file:
        writer = csv.DictWriter(
            file, fieldnames=list(rows[0].keys())
        )
        writer.writeheader()
        writer.writerows(rows)


def number(value):
    result = float(str(value).strip().rstrip("%"))

    require(
        math.isfinite(result),
        f"Valor numerico no valido: {value}",
    )

    return result


def statistics(values):
    data = np.asarray(values, dtype=float)

    require(data.size > 0, "Conjunto de datos vacio")
    require(np.isfinite(data).all(), "Datos no finitos")

    return {
        "muestras": int(data.size),
        "minimo": float(np.min(data)),
        "promedio": float(np.mean(data)),
        "mediana": float(np.median(data)),
        "p95": float(
            np.percentile(data, 95, method="linear")
        ),
        "maximo": float(np.max(data)),
        "desviacion_estandar": (
            float(np.std(data, ddof=1))
            if data.size > 1
            else None
        ),
    }


def memory_to_mib(value):
    match = re.fullmatch(
        r"\s*([\d.]+)\s*(B|kB|KB|MB|GB|TB|"
        r"KiB|MiB|GiB|TiB)\s*",
        value,
    )

    require(
        match is not None,
        f"Unidad de memoria desconocida: {value}",
    )

    amount = float(match.group(1))
    unit = match.group(2)

    factors = {
        "B": 1 / 1048576,
        "kB": 1000 / 1048576,
        "KB": 1000 / 1048576,
        "MB": 1000000 / 1048576,
        "GB": 1000000000 / 1048576,
        "TB": 1000000000000 / 1048576,
        "KiB": 1 / 1024,
        "MiB": 1,
        "GiB": 1024,
        "TiB": 1048576,
    }

    return amount * factors[unit]


def memory_usage(value):
    return memory_to_mib(value.split("/")[0].strip())


def latency_row(scenario, population, metric, values):
    return {
        "escenario": scenario,
        "poblacion": population,
        "indicador": metric,
        "unidad": "ms",
        **statistics(values),
    }


# ============================================================
# ANALISIS DE JMETER
# ============================================================

def analyze_scenario(config):
    name, users, expected, expected_ok, expected_rejected = config

    rows = read_csv(JTL / f"{name}.jtl")

    auth = [
        row for row in rows
        if row["label"] == "AUTH_LOGIN"
    ]

    flows = [
        row for row in rows
        if row["label"] == "PROCESS_AND_DOWNLOAD"
    ]

    successful = []
    rejected = []
    unexpected = []

    require(
        len(auth) == users,
        f"{name}: cantidad de autenticaciones incorrecta",
    )

    require(
        all(
            row["success"].lower() == "true"
            and row["outcome"] == "AUTH_SUCCESS"
            for row in auth
        ),
        f"{name}: autenticacion incorrecta",
    )

    require(
        len(flows) == expected,
        f"{name}: cantidad de intentos incorrecta",
    )

    for row in flows:
        valid_success = (
            row["success"].lower() == "true"
            and row["outcome"] == "SUCCESS"
            and row["integrity_ok"].lower() == "true"
            and row["process_status"] == "200"
            and row["download_status"] == "200"
            and row["output_sha256"] == REFERENCE_SHA256
            and row["filter"] == "gaussian"
        )

        valid_rejection = (
            row["success"].lower() == "false"
            and row["outcome"] == "CONTROLLED_REJECTION"
            and row["process_status"] == "429"
            and row["error_code"] in {
                "SERVICE_BUSY", "GPU_BUSY"
            }
        )

        if valid_success:
            UUID(row["job_id"])
            UUID(row["user_id"])

            kernel = number(row["kernel_ms"])
            processing = number(row["processing_ms"])

            require(
                kernel > 0 and processing >= kernel,
                f"{name}: metricas CUDA incorrectas",
            )

            successful.append(row)

        elif valid_rejection:
            rejected.append(row)

        else:
            unexpected.append(row)

    require(
        len(successful) == expected_ok,
        f"{name}: exitos distintos de los validados",
    )

    require(
        len(rejected) == expected_rejected,
        f"{name}: rechazos distintos de los validados",
    )

    require(
        not unexpected,
        f"{name}: existen errores inesperados",
    )

    jobs = [row["job_id"] for row in successful]

    require(
        len(jobs) == len(set(jobs)),
        f"{name}: identificadores duplicados",
    )

    start = min(
        int(row["timeStamp"]) for row in flows
    )

    finish = max(
        int(row["timeStamp"]) + int(row["elapsed"])
        for row in flows
    )

    duration = (finish - start) / 1000

    require(duration > 0, f"{name}: duracion invalida")

    summary = {
        "escenario": name,
        "usuarios_virtuales": users,
        "autenticaciones_exitosas": len(auth),
        "intentos": len(flows),
        "exitos": len(successful),
        "rechazos_controlados": len(rejected),
        "errores_inesperados": len(unexpected),
        "tasa_exito_pct": 100 * len(successful) / len(flows),
        "tasa_rechazo_pct": 100 * len(rejected) / len(flows),
        "tasa_error_pct": 100 * len(unexpected) / len(flows),
        "duracion_flujos_s": duration,
        "procesamientos_exitosos_s": len(successful) / duration,
        "intentos_s": len(flows) / duration,
        "integridad_exitos_pct": 100.0,
    }

    latencies = []

    for metric, field in LATENCY_FIELDS.items():
        values = [
            number(row[field]) for row in successful
        ]

        latencies.append(
            latency_row(name, "exitos", metric, values)
        )

    latencies.append(
        latency_row(
            name,
            "todos",
            "flujo_completo",
            [number(row["elapsed"]) for row in flows],
        )
    )

    latencies.append(
        latency_row(
            name,
            "autenticaciones",
            "autenticacion",
            [number(row["elapsed"]) for row in auth],
        )
    )

    if rejected:
        latencies.append(
            latency_row(
                name,
                "rechazos",
                "flujo_completo",
                [number(row["elapsed"]) for row in rejected],
            )
        )

    print(
        f"{name}: {len(successful)}/{len(flows)} exitos, "
        f"{len(rejected)} rechazos, "
        f"{len(unexpected)} errores"
    )

    return summary, latencies, jobs


# ============================================================
# ANALISIS DE RECURSOS
# ============================================================

def resource_row(scenario, component, metric, unit, values):
    return {
        "escenario": scenario,
        "componente": component,
        "indicador": metric,
        "unidad": unit,
        **statistics(values),
    }


def analyze_resources(scenario):
    gpu = read_csv(METRICS / f"{scenario}_gpu.csv")
    docker = read_csv(METRICS / f"{scenario}_docker.csv")

    require(bool(gpu), f"{scenario}: sin muestras GPU")
    require(bool(docker), f"{scenario}: sin muestras Docker")

    results = []

    gpu_fields = [
        ("utilizacion_gpu", "gpu_util_percent", "%"),
        ("utilizacion_memoria_gpu", "memory_util_percent", "%"),
        ("memoria_gpu", "memory_used_mib", "MiB"),
        ("temperatura_gpu", "temperature_c", "C"),
        ("potencia_gpu", "power_w", "W"),
    ]

    for metric, field, unit in gpu_fields:
        results.append(
            resource_row(
                scenario,
                "GPU",
                metric,
                unit,
                [number(row[field]) for row in gpu],
            )
        )

    results.append(
        resource_row(
            scenario,
            "GPU",
            "ocupacion_vram",
            "%",
            [
                100 * number(row["memory_used_mib"])
                / number(row["memory_total_mib"])
                for row in gpu
            ],
        )
    )

    containers = {
        "upsglam-compose-backend": "Java",
        "upsglam-compose-gpu": "Python",
    }

    for container, component in containers.items():
        samples = [
            row for row in docker
            if row["container"] == container
        ]

        require(
            bool(samples),
            f"{scenario}: sin muestras de {container}",
        )

        fields = [
            (
                "cpu",
                "%",
                [number(row["cpu_percent"]) for row in samples],
            ),
            (
                "memoria",
                "MiB",
                [
                    memory_usage(row["memory_usage"])
                    for row in samples
                ],
            ),
            (
                "memoria_porcentaje",
                "%",
                [
                    number(row["memory_percent"])
                    for row in samples
                ],
            ),
        ]

        for metric, unit, values in fields:
            results.append(
                resource_row(
                    scenario,
                    component,
                    metric,
                    unit,
                    values,
                )
            )

    return results


# ============================================================
# COMPARACION DE REPRODUCIBILIDAD
# ============================================================

def get_latency(latencies, scenario, metric):
    return next(
        row for row in latencies
        if row["escenario"] == scenario
        and row["poblacion"] == "exitos"
        and row["indicador"] == metric
    )


def compare_reproducibility(summaries, latencies):
    index = {
        row["escenario"]: row for row in summaries
    }

    e2 = index["E2_MODERATE"]
    e6 = index["E6_REPEAT"]

    comparison = []

    def add(metric, unit, original, repeated):
        comparison.append({
            "indicador": metric,
            "unidad": unit,
            "E2": original,
            "E6": repeated,
            "variacion_pct": (
                100 * (repeated - original) / original
                if original != 0
                else None
            ),
        })

    for metric in LATENCY_FIELDS:
        a = get_latency(
            latencies, "E2_MODERATE", metric
        )

        b = get_latency(
            latencies, "E6_REPEAT", metric
        )

        for field in ["promedio", "mediana", "p95"]:
            add(
                f"{metric}_{field}",
                "ms",
                a[field],
                b[field],
            )

    add(
        "rendimiento_efectivo",
        "procesamientos/s",
        e2["procesamientos_exitosos_s"],
        e6["procesamientos_exitosos_s"],
    )

    add(
        "tasa_exito",
        "%",
        e2["tasa_exito_pct"],
        e6["tasa_exito_pct"],
    )

    return comparison


# ============================================================
# GENERACION DE GRAFICAS
# ============================================================

def save_chart(fig, filename):
    fig.tight_layout()

    fig.savefig(
        CHARTS / filename,
        dpi=300,
        bbox_inches="tight",
        facecolor="white",
    )

    plt.close(fig)


def generate_charts(summaries, latencies, resources):
    main = [
        row for row in summaries
        if row["escenario"] in MAIN_SCENARIOS
    ]

    labels = [
        row["escenario"].split("_")[0]
        for row in main
    ]

    x = np.arange(len(main))

    # Grafica 1: resultados por escenario

    successes = [row["exitos"] for row in main]
    rejections = [row["rechazos_controlados"] for row in main]

    fig, ax = plt.subplots(figsize=(10, 5))

    ax.bar(x, successes, label="Exitos")
    ax.bar(
        x,
        rejections,
        bottom=successes,
        label="Rechazos controlados",
    )

    ax.set_xticks(x, labels)
    ax.set_ylabel("Solicitudes")
    ax.set_title("Resultados experimentales de UPSGlam")
    ax.legend()

    save_chart(fig, "01_resultados_escenarios.png")

    # Grafica 2: latencias exitosas

    stats = [
        get_latency(
            latencies,
            row["escenario"],
            "flujo_completo",
        )
        for row in main
    ]

    fig, ax = plt.subplots(figsize=(10, 5))

    for offset, field, label in [
        (-0.25, "promedio", "Promedio"),
        (0, "mediana", "Mediana"),
        (0.25, "p95", "P95"),
    ]:
        ax.bar(
            x + offset,
            [row[field] for row in stats],
            width=0.25,
            label=label,
        )

    ax.set_xticks(x, labels)
    ax.set_ylabel("Tiempo (ms)")
    ax.set_title("Latencia de procesamientos exitosos")
    ax.legend()

    save_chart(fig, "02_latencias.png")

    # Grafica 3: rendimiento efectivo

    fig, ax = plt.subplots(figsize=(10, 5))

    ax.bar(
        x,
        [
            row["procesamientos_exitosos_s"]
            for row in main
        ],
    )

    ax.set_xticks(x, labels)
    ax.set_ylabel("Procesamientos exitosos/s")
    ax.set_title("Rendimiento efectivo del sistema")

    save_chart(fig, "03_rendimiento.png")

    # Grafica 4: rechazo segun concurrencia

    load = main[:4]

    fig, ax = plt.subplots(figsize=(9, 5))

    ax.plot(
        [row["usuarios_virtuales"] for row in load],
        [row["tasa_rechazo_pct"] for row in load],
        marker="o",
        linewidth=2,
    )

    ax.set_xticks([1, 2, 4, 8])
    ax.set_ylim(0, 100)
    ax.set_xlabel("Usuarios virtuales")
    ax.set_ylabel("Rechazos (%)")
    ax.set_title("Control de concurrencia")
    ax.grid(alpha=0.25)

    save_chart(fig, "04_control_concurrencia.png")

    # Grafica 5: tiempos del kernel CUDA

    kernels = [
        get_latency(
            latencies,
            row["escenario"],
            "kernel_cuda",
        )
        for row in main
    ]

    fig, ax = plt.subplots(figsize=(10, 5))

    ax.bar(
        x - 0.2,
        [row["mediana"] for row in kernels],
        width=0.4,
        label="Mediana",
    )

    ax.bar(
        x + 0.2,
        [row["p95"] for row in kernels],
        width=0.4,
        label="P95",
    )

    ax.set_xticks(x, labels)
    ax.set_ylabel("Tiempo CUDA (ms)")
    ax.set_title("Tiempo de ejecucion del kernel Gaussian")
    ax.legend()

    save_chart(fig, "05_kernel_cuda.png")

    # Grafica 6: utilizacion GPU

    gpu = [
        row for row in resources
        if row["componente"] == "GPU"
        and row["indicador"] == "utilizacion_gpu"
    ]

    fig, ax = plt.subplots(figsize=(10, 5))

    ax.bar(
        x - 0.2,
        [row["promedio"] for row in gpu],
        width=0.4,
        label="Promedio observado",
    )

    ax.bar(
        x + 0.2,
        [row["maximo"] for row in gpu],
        width=0.4,
        label="Maximo observado",
    )

    ax.set_xticks(x, labels)
    ax.set_ylim(0, 100)
    ax.set_ylabel("Utilizacion GPU (%)")
    ax.set_title("Monitoreo periodico de GPU")
    ax.legend()

    save_chart(fig, "06_utilizacion_gpu.png")

    # Grafica 7: memoria VRAM

    vram = [
        row for row in resources
        if row["componente"] == "GPU"
        and row["indicador"] == "ocupacion_vram"
    ]

    fig, ax = plt.subplots(figsize=(10, 5))

    ax.bar(x, [row["maximo"] for row in vram])
    ax.set_xticks(x, labels)
    ax.set_ylim(0, 100)
    ax.set_ylabel("Ocupacion VRAM (%)")
    ax.set_title("Ocupacion maxima de VRAM observada")

    save_chart(fig, "07_memoria_vram.png")

    # Grafica 8: reproducibilidad E2 y E6

    original = get_latency(
        latencies, "E2_MODERATE", "flujo_completo"
    )

    repeated = get_latency(
        latencies, "E6_REPEAT", "flujo_completo"
    )

    fields = ["promedio", "mediana", "p95"]
    positions = np.arange(len(fields))

    fig, ax = plt.subplots(figsize=(9, 5))

    ax.bar(
        positions - 0.2,
        [original[field] for field in fields],
        width=0.4,
        label="E2 - Original",
    )

    ax.bar(
        positions + 0.2,
        [repeated[field] for field in fields],
        width=0.4,
        label="E6 - Repeticion",
    )

    ax.set_xticks(
        positions, ["Promedio", "Mediana", "P95"]
    )

    ax.set_ylabel("Tiempo (ms)")
    ax.set_title("Comparacion de reproducibilidad")
    ax.legend()

    save_chart(fig, "08_reproducibilidad.png")

    # Grafica 9: recuperacion E1 y E5

    before = get_latency(
        latencies, "E1_LOW", "flujo_completo"
    )

    after = get_latency(
        latencies, "E5_RECOVERY", "flujo_completo"
    )

    fig, ax = plt.subplots(figsize=(9, 5))

    ax.bar(
        positions - 0.2,
        [before[field] for field in fields],
        width=0.4,
        label="E1 - Antes",
    )

    ax.bar(
        positions + 0.2,
        [after[field] for field in fields],
        width=0.4,
        label="E5 - Despues",
    )

    ax.set_xticks(
        positions, ["Promedio", "Mediana", "P95"]
    )

    ax.set_ylabel("Tiempo (ms)")
    ax.set_title("Recuperacion posterior al estres")
    ax.legend()

    save_chart(fig, "09_recuperacion.png")

    # Graficas 10 y 11: recursos de contenedores

    for metric, unit, filename in [
        ("cpu", "%", "10_cpu_contenedores.png"),
        ("memoria", "MiB", "11_ram_contenedores.png"),
    ]:
        fig, ax = plt.subplots(figsize=(10, 5))

        for offset, component in [
            (-0.2, "Java"),
            (0.2, "Python"),
        ]:
            selected = [
                row for row in resources
                if row["componente"] == component
                and row["indicador"] == metric
            ]

            ax.bar(
                x + offset,
                [row["promedio"] for row in selected],
                width=0.4,
                label=component,
            )

        ax.set_xticks(x, labels)
        ax.set_ylabel(f"{metric.upper()} ({unit})")
        ax.set_title(
            f"Consumo promedio de {metric.upper()}"
        )
        ax.legend()

        save_chart(fig, filename)


# ============================================================
# EJECUCION PRINCIPAL
# ============================================================

def main():
    print("=" * 65)
    print("UPSGlam - CONSOLIDACION EXPERIMENTAL")
    print("=" * 65)

    summaries = []
    latencies = []
    resources = []
    all_jobs = []

    for config in SCENARIOS:
        summary, stats, jobs = analyze_scenario(config)

        summaries.append(summary)
        latencies.extend(stats)
        all_jobs.extend(jobs)

    for scenario in MAIN_SCENARIOS:
        resources.extend(analyze_resources(scenario))

    comparison = compare_reproducibility(
        summaries, latencies
    )

    totals = {
        field: sum(row[field] for row in summaries)
        for field in [
            "intentos",
            "exitos",
            "rechazos_controlados",
            "errores_inesperados",
        ]
    }

    require(
        totals == {
            "intentos": 179,
            "exitos": 95,
            "rechazos_controlados": 84,
            "errores_inesperados": 0,
        },
        f"Totales inconsistentes: {totals}",
    )

    require(
        len(all_jobs) == len(set(all_jobs)) == 95,
        "Identificadores duplicados entre escenarios",
    )

    write_csv(
        OUTPUT / "resumen_escenarios.csv",
        summaries,
    )

    write_csv(
        OUTPUT / "estadisticas_latencia.csv",
        latencies,
    )

    write_csv(
        OUTPUT / "resumen_recursos.csv",
        resources,
    )

    write_csv(
        OUTPUT / "comparacion_reproducibilidad.csv",
        comparison,
    )

    result = {
        "proyecto": "UPSGlam",
        "metodologia": {
            "percentil": "interpolacion lineal",
            "desviacion": "muestral, ddof=1",
            "latencia_principal": "solicitudes exitosas",
            "rendimiento": (
                "exitos / intervalo entre primer inicio "
                "y ultima finalizacion de procesamiento"
            ),
            "recursos": "muestreo periodico observado",
            "calentamiento_separado": True,
            "piloto_separado": True,
            "identidades_reales": 2,
        },
        "totales": totals,
        "escenarios": summaries,
        "latencias": latencies,
        "recursos": resources,
        "reproducibilidad": comparison,
    }

    with (
        OUTPUT / "resultados_consolidados.json"
    ).open("w", encoding="utf-8") as file:
        json.dump(
            result,
            file,
            indent=2,
            ensure_ascii=False,
            allow_nan=False,
        )

    generate_charts(
        summaries,
        latencies,
        resources,
    )

    print("-" * 65)

    for key, value in totals.items():
        print(f"{key}: {value}")

    print(f"Identificadores unicos: {len(set(all_jobs))}")
    print("Archivos consolidados: 5")
    print("Graficas generadas: 11")
    print("VALIDACION ESTADISTICA CORRECTA")
    print("=" * 65)


if __name__ == "__main__":
    main()

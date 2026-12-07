
extern "C" __global__
void mean_filter(
    const float* input,
    float* output,
    const int width,
    const int height
) {
    // Coordenadas globales del pixel
    const int x = blockIdx.x * blockDim.x + threadIdx.x;
    const int y = blockIdx.y * blockDim.y + threadIdx.y;

    // Evitar accesos fuera de los limites
    if (x >= width || y >= height) {
        return;
    }

    // Procesamiento de los tres canales RGB
    for (int c = 0; c < 3; c++) {

        float sum = 0.0f;

        // Ventana de convolucion 3x3
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {

                // Replicacion de bordes
                const int nx = max(0, min(x + dx, width - 1));
                const int ny = max(0, min(y + dy, height - 1));

                const int index = (ny * width + nx) * 3 + c;

                sum += input[index];
            }
        }

        const int output_index = (y * width + x) * 3 + c;

        output[output_index] = sum / 9.0f;
    }
}

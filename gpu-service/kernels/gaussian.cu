
extern "C" __global__
void gaussian_filter(
    const float* input,
    float* output,
    const int width,
    const int height
) {
    const int x = blockIdx.x * blockDim.x + threadIdx.x;
    const int y = blockIdx.y * blockDim.y + threadIdx.y;

    if (x >= width || y >= height) {
        return;
    }

    const float mask[9] = {
        1.0f, 2.0f, 1.0f,
        2.0f, 4.0f, 2.0f,
        1.0f, 2.0f, 1.0f
    };

    for (int c = 0; c < 3; c++) {

        float sum = 0.0f;

        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {

                const int nx =
                    max(0, min(x + dx, width - 1));

                const int ny =
                    max(0, min(y + dy, height - 1));

                const int index =
                    (ny * width + nx) * 3 + c;

                const int mask_index =
                    (dy + 1) * 3 + (dx + 1);

                sum += input[index] * mask[mask_index];
            }
        }

        const int output_index =
            (y * width + x) * 3 + c;

        output[output_index] = sum / 16.0f;
    }
}


package ec.edu.ups.upsglam.model;

import org.springframework.http.MediaType;

public record ValidatedInputImage(

        String originalName,

        MediaType contentType,

        String extension,

        byte[] bytes,

        int width,

        int height,

        String sha256

) {

    public long sizeBytes() {

        return bytes.length;
    }

    @Override
    public String toString() {

        return "ValidatedInputImage["

                + "contentType=" + contentType

                + ", width=" + width

                + ", height=" + height

                + ", sizeBytes=" + sizeBytes()

                + ", sha256=" + sha256

                + "]";
    }
}

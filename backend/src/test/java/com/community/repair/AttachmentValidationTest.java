package com.community.repair;

import org.junit.jupiter.api.Test;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import static org.assertj.core.api.Assertions.assertThat;

class AttachmentValidationTest {
    @Test void acceptsDecodedImagesAndRejectsRenamedText() throws Exception {
        var bytes=new ByteArrayOutputStream();javax.imageio.ImageIO.write(new BufferedImage(3,3,BufferedImage.TYPE_INT_RGB),"png",bytes);
        assertThat(AttachmentController.detect(bytes.toByteArray())).isEqualTo("image/png");
        assertThat(AttachmentController.detect("<svg onload='alert(1)'>not an image</svg>".getBytes())).isNull();
    }
    @Test void rejectsForgedWebpHeader(){
        byte[] bytes=new byte[32];System.arraycopy("RIFF".getBytes(),0,bytes,0,4);bytes[4]=24;
        System.arraycopy("WEBPVP8 ".getBytes(),0,bytes,8,8);
        assertThat(AttachmentController.detect(bytes)).isNull();
    }
}

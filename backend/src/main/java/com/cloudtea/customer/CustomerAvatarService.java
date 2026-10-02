package com.cloudtea.customer;

import com.cloudtea.identity.ActorContext;
import com.cloudtea.shared.api.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;

@Service
public class CustomerAvatarService {
    public static final int MAX_BYTES = 2 * 1024 * 1024;
    public static final int MAX_BASE64 = ((MAX_BYTES + 2) / 3) * 4;
    private final JdbcClient jdbc;
    private final ActorContext actors;
    public CustomerAvatarService(JdbcClient jdbc, ActorContext actors) { this.jdbc=jdbc; this.actors=actors; }

    @Transactional
    public Map<String,Object> upload(String imageBase64, String mediaType) {
        var actor=actors.requireCustomer();
        if (!"image/jpeg".equals(mediaType) && !"image/png".equals(mediaType))
            throw bad("AVATAR_TYPE", "请选择 JPG 或 PNG 图片");
        if(imageBase64==null || imageBase64.isBlank() || imageBase64.length()>MAX_BASE64)
            throw bad("AVATAR_SIZE", "头像图片不能为空且不能超过 2MB");
        byte[] original;
        try { original=Base64.getDecoder().decode(imageBase64); }
        catch(IllegalArgumentException e) { throw bad("AVATAR_CONTENT", "头像图片内容无效，请重新选择"); }
        if(original.length==0 || original.length>MAX_BYTES) throw bad("AVATAR_SIZE", "头像图片不能为空且不能超过 2MB");
        Image image=normalize(original,mediaType);
        UUID id=UUID.randomUUID();
        // Serialize replacement per account and retain only its current asset, not temporary file paths.
        jdbc.sql("SELECT id FROM platform_user WHERE id=:user::uuid FOR UPDATE").param("user",actor.actorId()).query(UUID.class).single();
        jdbc.sql("""
                INSERT INTO customer_avatar(id,user_id,image_bytes,media_type,sha256,width,height)
                VALUES (:id,:user::uuid,:bytes,'image/jpeg',:hash,:width,:height)
                ON CONFLICT(user_id) DO UPDATE SET id=EXCLUDED.id,image_bytes=EXCLUDED.image_bytes,
                  media_type=EXCLUDED.media_type,sha256=EXCLUDED.sha256,width=EXCLUDED.width,
                  height=EXCLUDED.height,updated_at=now()
                """).param("id",id).param("user",actor.actorId()).param("bytes",image.bytes())
                .param("hash",image.sha256()).param("width",image.width()).param("height",image.height()).update();
        String url="/api/v1/public/avatars/"+id;
        jdbc.sql("UPDATE platform_user SET avatar_url=:url WHERE id=:user::uuid").param("url",url).param("user",actor.actorId()).update();
        return Map.of("avatarUrl",url,"mediaType","image/jpeg","sha256",image.sha256(),"width",image.width(),"height",image.height());
    }

    public Image read(UUID id) {
        return jdbc.sql("SELECT image_bytes,sha256,width,height FROM customer_avatar WHERE id=:id").param("id",id)
                .query((rs,row)->new Image(rs.getBytes("image_bytes"),rs.getString("sha256"),rs.getInt("width"),rs.getInt("height")))
                .optional().orElseThrow(()->new ApiException(HttpStatus.NOT_FOUND,"AVATAR_NOT_FOUND","头像不存在"));
    }

    private static Image normalize(byte[] bytes,String declaredType) {
        try(var input=ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers=ImageIO.getImageReaders(input);
            if(!readers.hasNext()) throw bad("AVATAR_CONTENT","请选择有效的 JPG 或 PNG 图片");
            var reader=readers.next();
            try {
                reader.setInput(input,true,true);
                String format=reader.getFormatName().toLowerCase(java.util.Locale.ROOT);
                String actualType=switch(format) { case "png" -> "image/png"; case "jpg","jpeg" -> "image/jpeg"; default -> ""; };
                if(!actualType.equals(declaredType)) throw bad("AVATAR_TYPE","图片类型与内容不一致，请重新选择");
                int width=reader.getWidth(0),height=reader.getHeight(0);
                if(width<1 || height<1 || (long)width*height>20_000_000L || width>12000 || height>12000)
                    throw bad("AVATAR_DIMENSIONS","图片尺寸过大，请裁剪后重试");
                double scale=Math.min(1d,512d/Math.max(width,height));
                int w=Math.max(1,(int)Math.round(width*scale)),h=Math.max(1,(int)Math.round(height*scale));
                BufferedImage normalized=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
                var graphics=normalized.createGraphics();
                try {
                    graphics.setColor(Color.WHITE);graphics.fillRect(0,0,w,h);
                    graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                    graphics.drawImage(reader.read(0),0,0,w,h,null);
                } finally { graphics.dispose(); }
                var output=new ByteArrayOutputStream();
                if(!ImageIO.write(normalized,"jpeg",output)) throw bad("AVATAR_CONTENT","无法处理头像图片");
                byte[] result=output.toByteArray();
                return new Image(result,HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(result)),w,h);
            } finally { reader.dispose(); }
        } catch(ApiException e) { throw e; }
        catch(Exception e) { throw bad("AVATAR_CONTENT","头像图片无法读取，请重新选择"); }
    }
    public record Image(byte[] bytes,String sha256,int width,int height) {}
    private static ApiException bad(String code,String message) { return new ApiException(HttpStatus.BAD_REQUEST,code,message); }
}

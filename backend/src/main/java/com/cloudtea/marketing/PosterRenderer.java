package com.cloudtea.marketing;

import com.cloudtea.merchantworkflow.WorkflowConfiguration;
import com.cloudtea.merchantworkflow.WorkflowRepository;
import com.cloudtea.shared.api.ApiException;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;

@Component
public class PosterRenderer {
    public record Rendered(byte[] bytes,int width,int height,String fontHash) {}
    private final WorkflowConfiguration config;
    private volatile Font font;
    private volatile String fontHash;
    public PosterRenderer(WorkflowConfiguration config){this.config=config;}
    private synchronized Font font() {
        if(font!=null)return font;
        if(config.fontPath()==null||config.fontPath().isBlank())throw unavailable();
        try {
            byte[] bytes=Files.readAllBytes(Path.of(config.fontPath()));
            Font loaded=Font.createFonts(new ByteArrayInputStream(bytes))[0];
            if(loaded.canDisplayUpTo("知茶智坊新品到店预约试饮价格")!=-1)throw unavailable();
            font=loaded;fontHash=WorkflowRepository.sha(bytes);return font;
        }catch(Exception ex){throw unavailable();}
    }
    public String fontFingerprint(){font();return fontHash;}
    public Rendered render(String kind,BufferedImage source,JsonNode copy,String productName,String price) {
        Font base=font();int width=kind.equals("BANNER")?1500:kind.equals("CARD")?750:1080;
        int height=kind.equals("BANNER")?640:kind.equals("CARD")?750:1440;
        BufferedImage canvas=new BufferedImage(width,height,BufferedImage.TYPE_INT_RGB);Graphics2D g=canvas.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            Color green=new Color(20,63,54),cream=new Color(248,245,235),gold=new Color(210,181,116);
            g.setColor(cream);g.fillRect(0,0,width,height);
            if(kind.equals("BANNER")) {
                g.setColor(green);g.fillRect(0,0,800,height);
                text(g,base,30,gold,"知茶智坊 · 新茶到店",60,76,680,1,40);
                text(g,base,52,cream,copy.path("title").asText(),60,170,680,2,72);
                text(g,base,27,cream,copy.path("subtitle").asText(),60,340,680,2,40);
                text(g,base,25,cream,productName,60,450,680,2,35);
                text(g,base,45,gold,"¥"+price,60,580,360,1,50);
                text(g,base,25,cream,copy.path("cta").path("label").asText()+"  ›",520,574,225,1,35);
                photo(g,source,835,50,615,540);
            } else if(kind.equals("CARD")) {
                photo(g,source,24,24,702,470);
                text(g,base,32,green,copy.path("title").asText(),34,548,682,2,42);
                text(g,base,22,green,productName,34,646,682,2,28);
                text(g,base,32,green,"¥"+price,34,718,360,1,38);
                text(g,base,22,green,"查看茶品  ›",535,713,180,1,28);
            } else {
                g.setColor(green);g.fillRect(0,0,width,150);
                text(g,base,40,cream,"知茶智坊 · 新茶到店",60,96,960,1,52);
                photo(g,source,60,190,960,650);
                text(g,base,48,green,copy.path("title").asText(),60,930,960,2,65);
                text(g,base,29,green,copy.path("subtitle").asText(),60,1090,960,2,43);
                text(g,base,27,green,productName,60,1220,960,2,40);
                text(g,base,49,green,"¥"+price,60,1370,480,1,55);
                text(g,base,30,green,copy.path("cta").path("label").asText()+"  ›",720,1365,300,1,42);
            }
        } finally{g.dispose();}
        try{var output=new ByteArrayOutputStream();ImageIO.write(canvas,"png",output);return new Rendered(output.toByteArray(),width,height,fontHash);}
        catch(IOException ex){throw unavailable();}
    }
    private void text(Graphics2D g,Font base,float size,Color color,String value,int x,int y,int width,int maxLines,int lineHeight) {
        if(value.isEmpty())return;
        if(base.canDisplayUpTo(value)!=-1)throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,"TEXT_UNSUPPORTED","字体不支持部分字符，请修改文案");
        g.setFont(base.deriveFont(size));g.setColor(color);FontMetrics metrics=g.getFontMetrics();
        List<String> lines=new ArrayList<>();StringBuilder current=new StringBuilder();
        for(int point:value.codePoints().toArray()) {
            String next=new String(Character.toChars(point));
            if(point=='\n'){lines.add(current.toString());current.setLength(0);continue;}
            if(metrics.stringWidth(current+next)>width&&!current.isEmpty()){lines.add(current.toString());current.setLength(0);}current.append(next);
        }
        if(!current.isEmpty())lines.add(current.toString());
        if(lines.size()>maxLines)throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,"TEXT_OVERFLOW","文案超出图片模板空间，请缩短标题、副标题或商品名称");
        for(String line:lines){g.drawString(line,x,y);y+=lineHeight;}
    }
    private void photo(Graphics2D g,BufferedImage source,int x,int y,int w,int h) {
        Shape previous=g.getClip();g.setClip(new RoundRectangle2D.Double(x,y,w,h,24,24));g.setColor(Color.WHITE);g.fillRect(x,y,w,h);
        // Contain the complete product photo: never crop packaging or labels by default.
        double scale=Math.min((double)w/source.getWidth(),(double)h/source.getHeight());int dw=(int)(source.getWidth()*scale),dh=(int)(source.getHeight()*scale);
        g.drawImage(source,x+(w-dw)/2,y+(h-dh)/2,dw,dh,null);g.setClip(previous);
    }
    private static ApiException unavailable(){return new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"MEDIA_RENDERER_UNAVAILABLE","图片渲染字体未配置或不可读取");}
}

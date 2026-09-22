package com.cloudtea.integration.ocr;

import com.cloudtea.shared.api.ApiException;
import com.tencentcloudapi.ocr.v20181119.OcrClient;
import com.tencentcloudapi.ocr.v20181119.models.GeneralAccurateOCRRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import java.util.*;

@Component
@ConditionalOnProperty(name="cloudtea.tencent.ocr-enabled",havingValue="true")
public class TencentOcrGateway implements OcrGateway {
    private final OcrClient client;
    public TencentOcrGateway(OcrClient client){this.client=client;}
    public boolean configured(){return true;}
    public Result recognize(byte[] image,String mediaType){
        if(image.length>7*1024*1024)throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE,"OCR_IMAGE_TOO_LARGE","OCR 图片请压缩到 7MB 以内");
        try{
            var request=new GeneralAccurateOCRRequest();request.setImageBase64(Base64.getEncoder().encodeToString(image));
            var response=client.GeneralAccurateOCR(request);
            List<TextBlock> blocks=new ArrayList<>();StringJoiner text=new StringJoiner("\n");
            if(response.getTextDetections()!=null)for(var detection:response.getTextDetections()){
                var p=detection.getItemPolygon();String value=detection.getDetectedText();text.add(value);
                blocks.add(new TextBlock(value,p==null?0:p.getX().intValue(),p==null?0:p.getY().intValue(),p==null?0:p.getWidth().intValue(),p==null?0:p.getHeight().intValue(),detection.getConfidence()==null?0:detection.getConfidence()/100.0));
            }
            return new Result(response.getRequestId(),text.toString(),blocks);
        }catch(ApiException e){throw e;}catch(Exception e){throw new ApiException(HttpStatus.BAD_GATEWAY,"OCR_PROVIDER_UNAVAILABLE","OCR 调用失败，请重试或人工录入");}
    }
}

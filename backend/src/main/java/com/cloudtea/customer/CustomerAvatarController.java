package com.cloudtea.customer;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class CustomerAvatarController {
    private final CustomerAvatarService avatars;
    public CustomerAvatarController(CustomerAvatarService avatars) { this.avatars=avatars; }
    @PostMapping(value="/me/profile/avatar",consumes=MediaType.APPLICATION_JSON_VALUE)
    Map<String,Object> upload(@Valid @RequestBody Upload request) { return avatars.upload(request.imageBase64(),request.mediaType()); }
    @GetMapping("/public/avatars/{id}")
    ResponseEntity<byte[]> image(@PathVariable UUID id) {
        var image=avatars.read(id);
        return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG).contentLength(image.bytes().length)
                .cacheControl(CacheControl.noCache()).eTag(image.sha256()).header("X-Content-Type-Options","nosniff").body(image.bytes());
    }
    public record Upload(@NotBlank @Size(max=CustomerAvatarService.MAX_BASE64) String imageBase64,@NotBlank @Size(max=40) String mediaType) {}
}

package com.globalunderscore.gupay.payment.api;

import com.globalunderscore.gupay.payment.CheckoutService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Public API of the checkout page. The token of the link is the only credential; responses are never cached. */
@RestController
public class CheckoutController {

    private final CheckoutService checkout;

    public CheckoutController(CheckoutService checkout) {
        this.checkout = checkout;
    }

    @GetMapping("/checkout-api/v1/sessions/{token}")
    public ResponseEntity<CheckoutApi.Session> session(@PathVariable String token, HttpServletRequest request) {
        return noStore(checkout.session(token, request.getRemoteAddr()));
    }

    @PostMapping("/checkout-api/v1/sessions/{token}/phone-lookup")
    public ResponseEntity<CheckoutApi.PhoneLookupResult> lookup(@PathVariable String token, @RequestBody CheckoutApi.PhoneLookup body,
                                                                HttpServletRequest request) {
        return noStore(checkout.lookupPhone(token, body.phoneNumber(), request.getRemoteAddr()));
    }

    @PostMapping("/checkout-api/v1/sessions/{token}/attempts")
    public ResponseEntity<CheckoutApi.Session> start(@PathVariable String token, @RequestBody CheckoutApi.StartAttempt body,
                                                     HttpServletRequest request) {
        return noStore(checkout.start(token, body, request.getRemoteAddr()));
    }

    @PostMapping("/checkout-api/v1/sessions/{token}/cancel")
    public ResponseEntity<CheckoutApi.Session> cancel(@PathVariable String token, HttpServletRequest request) {
        return noStore(checkout.cancel(token, request.getRemoteAddr()));
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("Referrer-Policy", "no-referrer").body(body);
    }
}

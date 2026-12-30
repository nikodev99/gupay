package com.globalunderscore.gupay.admin;

import com.globalunderscore.gupay.admin.AdminViews.Reason;
import com.globalunderscore.gupay.security.Actors;
import com.globalunderscore.gupay.security.Roles;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Admin: configuration (SUPER_ADMIN writes, everyone with a GU Pay role reads; secrets are never readable). */
@RestController
@RequestMapping("/admin/v1")
public class AdminConfigController {

    private final AdminConfigService config;

    public AdminConfigController(AdminConfigService config) {
        this.config = config;
    }

    @GetMapping("/merchants")
    @PreAuthorize(Roles.VIEW)
    public List<AdminViews.MerchantRow> merchants() {
        return config.merchants();
    }

    @PostMapping("/merchants")
    @PreAuthorize(Roles.CONFIGURATION)
    public AdminViews.MerchantRow createMerchant(@RequestBody AdminViews.MerchantInput body, HttpServletRequest request) {
        return config.createMerchant(Actors.admin(request), body);
    }

    @PutMapping("/merchants/{id}")
    @PreAuthorize(Roles.CONFIGURATION)
    public AdminViews.MerchantRow updateMerchant(@PathVariable UUID id, @RequestBody AdminViews.MerchantInput body,
                                                 HttpServletRequest request) {
        return config.updateMerchant(Actors.admin(request), id, body);
    }

    @GetMapping("/merchants/{id}/provider-accounts")
    @PreAuthorize(Roles.VIEW)
    public List<AdminViews.ProviderAccountRow> providerAccounts(@PathVariable UUID id) {
        return config.providerAccounts(id);
    }

    @PostMapping("/merchants/{id}/provider-accounts")
    @PreAuthorize(Roles.CONFIGURATION)
    public AdminViews.ProviderAccountRow createProviderAccount(@PathVariable UUID id, @RequestBody AdminViews.ProviderAccountInput body,
                                                               HttpServletRequest request) {
        return config.createProviderAccount(Actors.admin(request), id, body);
    }

    @PutMapping("/provider-accounts/{id}")
    @PreAuthorize(Roles.CONFIGURATION)
    public AdminViews.ProviderAccountRow updateProviderAccount(@PathVariable UUID id, @RequestBody AdminViews.ProviderAccountInput body,
                                                               HttpServletRequest request) {
        return config.updateProviderAccount(Actors.admin(request), id, body);
    }

    @GetMapping("/merchants/{id}/capabilities")
    @PreAuthorize(Roles.VIEW)
    public List<AdminViews.CapabilityRow> capabilities(@PathVariable UUID id) {
        return config.capabilities(id);
    }

    @PostMapping("/merchants/{id}/capabilities")
    @PreAuthorize(Roles.CONFIGURATION)
    public AdminViews.CapabilityRow createCapability(@PathVariable UUID id, @RequestBody AdminViews.CapabilityInput body,
                                                     HttpServletRequest request) {
        return config.createCapability(Actors.admin(request), id, body);
    }

    @PutMapping("/capabilities/{id}")
    @PreAuthorize(Roles.CONFIGURATION)
    public AdminViews.CapabilityRow updateCapability(@PathVariable UUID id, @RequestBody AdminViews.CapabilityInput body,
                                                     HttpServletRequest request) {
        return config.updateCapability(Actors.admin(request), id, body);
    }

    @GetMapping("/provider-accounts/{id}/fee-rules")
    @PreAuthorize(Roles.FINANCIAL_VIEW)
    public List<AdminViews.FeeRuleRow> feeRules(@PathVariable UUID id) {
        return config.feeRules(id);
    }

    @PostMapping("/provider-accounts/{id}/fee-rules")
    @PreAuthorize(Roles.CONFIGURATION)
    public AdminViews.FeeRuleRow createFeeRule(@PathVariable UUID id, @RequestBody AdminViews.FeeRuleInput body, HttpServletRequest request) {
        return config.createFeeRule(Actors.admin(request), id, body);
    }

    @GetMapping("/tenants")
    @PreAuthorize(Roles.VIEW)
    public List<AdminViews.TenantRow> tenants() {
        return config.tenants();
    }

    @PostMapping("/tenants")
    @PreAuthorize(Roles.CONFIGURATION)
    public AdminViews.TenantRow createTenant(@RequestBody AdminViews.TenantInput body, HttpServletRequest request) {
        return config.createTenant(Actors.admin(request), body);
    }

    @PutMapping("/tenants/{id}")
    @PreAuthorize(Roles.CONFIGURATION)
    public AdminViews.TenantRow updateTenant(@PathVariable UUID id, @RequestBody AdminViews.TenantInput body, HttpServletRequest request) {
        return config.updateTenant(Actors.admin(request), id, body);
    }

    @GetMapping("/tenants/{id}/credentials")
    @PreAuthorize(Roles.CONFIGURATION)
    public List<AdminViews.CredentialRow> credentials(@PathVariable UUID id) {
        return config.credentials(id);
    }

    @PostMapping("/tenants/{id}/credentials")
    @PreAuthorize(Roles.CONFIGURATION)
    public AdminViews.CreatedCredential createCredential(@PathVariable UUID id, @RequestBody AdminViews.CredentialInput body,
                                                         HttpServletRequest request) {
        return config.createCredential(Actors.admin(request), id, body);
    }

    @PostMapping("/credentials/{id}/revoke")
    @PreAuthorize(Roles.CONFIGURATION)
    public AdminViews.CredentialRow revokeCredential(@PathVariable UUID id, @RequestBody Reason body, HttpServletRequest request) {
        return config.revokeCredential(Actors.admin(request), id, body.reason());
    }

    @GetMapping("/tenants/{id}/webhook-endpoints")
    @PreAuthorize(Roles.VIEW)
    public List<AdminViews.EndpointRow> endpoints(@PathVariable UUID id) {
        return config.endpoints(id);
    }

    @PostMapping("/tenants/{id}/webhook-endpoints")
    @PreAuthorize(Roles.CONFIGURATION)
    public AdminViews.CreatedSecret createEndpoint(@PathVariable UUID id, @RequestBody AdminViews.EndpointInput body,
                                                   HttpServletRequest request) {
        return config.createEndpoint(Actors.admin(request), id, body);
    }

    @PostMapping("/webhook-endpoints/{id}/rotate-secret")
    @PreAuthorize(Roles.CONFIGURATION)
    public AdminViews.CreatedSecret rotate(@PathVariable UUID id, @RequestBody Reason body, HttpServletRequest request) {
        return config.rotateSecret(Actors.admin(request), id, body.reason());
    }

    @PostMapping("/webhook-endpoints/{id}/disable")
    @PreAuthorize(Roles.CONFIGURATION)
    public AdminViews.EndpointRow disable(@PathVariable UUID id, @RequestBody Reason body, HttpServletRequest request) {
        return config.setEndpointStatus(Actors.admin(request), id, false, body.reason());
    }

    @PostMapping("/webhook-endpoints/{id}/enable")
    @PreAuthorize(Roles.CONFIGURATION)
    public AdminViews.EndpointRow enable(@PathVariable UUID id, @RequestBody Reason body, HttpServletRequest request) {
        return config.setEndpointStatus(Actors.admin(request), id, true, body.reason());
    }
}

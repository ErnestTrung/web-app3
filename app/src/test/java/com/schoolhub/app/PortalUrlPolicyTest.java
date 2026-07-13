package com.schoolhub.app;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PortalUrlPolicyTest {
    @Test
    public void acceptsPortalAndMicrosoftAuthentication() {
        assertTrue(PortalUrlPolicy.isTrustedInternalUrl(
                "https://iu.cmcu.edu.vn/congthongtin/Index.aspx#"));
        assertTrue(PortalUrlPolicy.isTrustedInternalUrl(
                "https://login.microsoftonline.com/common/oauth2/authorize"));
        assertTrue(PortalUrlPolicy.isTrustedInternalUrl(
                "https://device.login.microsoftonline.com/path"));
    }

    @Test
    public void rejectsLookalikeInsecureAndExternalUrls() {
        assertFalse(PortalUrlPolicy.isTrustedInternalUrl(
                "https://iu.cmcu.edu.vn.attacker.example/congthongtin/Index.aspx"));
        assertFalse(PortalUrlPolicy.isTrustedInternalUrl(
                "http://iu.cmcu.edu.vn/congthongtin/Index.aspx"));
        assertFalse(PortalUrlPolicy.isTrustedInternalUrl(
                "https://example.com/?next=iu.cmcu.edu.vn/congthongtin"));
        assertFalse(PortalUrlPolicy.isTrustedInternalUrl("not a url"));
    }

    @Test
    public void distinguishesAuthenticatedPortalFromLoginPage() {
        assertTrue(PortalUrlPolicy.isAuthenticatedPortalUrl(
                "https://iu.cmcu.edu.vn/congthongtin/Index.aspx#diemhoc"));
        assertFalse(PortalUrlPolicy.isAuthenticatedPortalUrl(
                "https://iu.cmcu.edu.vn/congthongtin/login.aspx"));
        assertFalse(PortalUrlPolicy.isAuthenticatedPortalUrl(
                "https://login.microsoftonline.com/common/oauth2/authorize"));
    }
}

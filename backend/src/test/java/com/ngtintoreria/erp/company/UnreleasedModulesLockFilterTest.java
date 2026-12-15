package com.ngtintoreria.erp.company;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.*;

class UnreleasedModulesLockFilterTest {
    private final UnreleasedModulesLockFilter filter=new UnreleasedModulesLockFilter();

    @Test void blocksFinancialAndPersonnelEndpointsEvenForPreviouslyBuiltModules() throws Exception{
        for(String path:new String[]{
            "/api/finance/accounts","/api/finance/letters/receivables",
            "/api/finance/treasury/bank-statements","/api/hr/employees","/api/hr/attendance"
        }){
            var request=new MockHttpServletRequest("POST",path);
            var response=new MockHttpServletResponse();
            var chain=new MockFilterChain();
            filter.doFilter(request,response,chain);
            assertEquals(423,response.getStatus(),path);
            assertNull(chain.getRequest(),"El endpoint no debe ejecutarse: "+path);
            assertTrue(response.getContentAsString().contains("\"moduleStatus\":\"LOCKED\""));
        }
    }

    @Test void allowsCompanyInstallationApiAndExistingCommercialModules() throws Exception{
        for(String path:new String[]{
            "/api/company/installation","/api/company/branding",
            "/api/clients","/api/orders","/api/inventory/items"
        }){
            var request=new MockHttpServletRequest("GET",path);
            var response=new MockHttpServletResponse();
            var chain=new MockFilterChain();
            filter.doFilter(request,response,chain);
            assertNotNull(chain.getRequest(),path);
            assertEquals(200,response.getStatus(),path);
        }
    }

    @Test void preflightRemainsAvailableForCorsHandling() throws Exception{
        var request=new MockHttpServletRequest("OPTIONS","/api/finance/accounts");
        var response=new MockHttpServletResponse();
        var chain=new MockFilterChain();
        filter.doFilter(request,response,chain);
        assertNotNull(chain.getRequest());
    }

    @Test void strictPrefixAvoidsAccidentalLockingOfSimilarRoutes(){
        assertTrue(UnreleasedModulesLockFilter.blockedPath("/api/hr"));
        assertTrue(UnreleasedModulesLockFilter.blockedPath("/api/finance"));
        assertFalse(UnreleasedModulesLockFilter.blockedPath("/api/hristics"));
        assertFalse(UnreleasedModulesLockFilter.blockedPath("/api/financesummary"));
        assertFalse(UnreleasedModulesLockFilter.blockedPath("/api/company/installation"));
    }
}

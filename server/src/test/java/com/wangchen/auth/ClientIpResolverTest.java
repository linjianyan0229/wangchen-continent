package com.wangchen.auth;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import static org.assertj.core.api.Assertions.*;

class ClientIpResolverTest {
    @Test void normalizesEquivalentAddressesWithoutDnsNames() {
        for (String ip : new String[]{"::1", "0:0:0:0:0:0:0:1", "127.0.0.1:8080", "[::1]:80", "::ffff:127.0.0.1"})
            assertThat(ClientIpResolver.normalize(ip)).isEqualTo("127.0.0.1");
        assertThat(ClientIpResolver.normalize(" 192.168.001.010 " )).isEqualTo("192.168.1.10");
        assertThat(ClientIpResolver.normalize("2001:DB8::1")).isEqualTo(ClientIpResolver.normalize("2001:db8:0:0:0:0:0:1"));
        for (String bad : new String[]{"localhost","999.1.1.1","1.1.1","garbage",""})
            assertThatThrownBy(() -> ClientIpResolver.normalize(bad)).isInstanceOf(com.wangchen.common.BusinessException.class);
    }

    @Test void ignoresSpoofedHeadersUnlessEveryTransportHopIsTrusted() {
        var request = new MockHttpServletRequest();
        request.setRemoteAddr("198.51.100.4");
        request.addHeader("X-Forwarded-For","203.0.113.99");
        assertThat(new ClientIpResolver(false,"").resolve(request)).isEqualTo("198.51.100.4");
        assertThat(new ClientIpResolver(true,"172.30.0.0/24").resolve(request)).isEqualTo("198.51.100.4");
        request.setRemoteAddr("172.30.0.4");
        request.removeHeader("X-Forwarded-For");
        request.addHeader("X-Forwarded-For","203.0.113.99, 198.51.100.4, 172.30.0.1");
        assertThat(new ClientIpResolver(true,"172.30.0.0/24").resolve(request)).isEqualTo("198.51.100.4");
        request.removeHeader("X-Forwarded-For");
        request.addHeader("X-Forwarded-For","bad");
        assertThatThrownBy(() -> new ClientIpResolver(true,"172.30.0.0/24").resolve(request)).isInstanceOf(com.wangchen.common.BusinessException.class);
    }
}

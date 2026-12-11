package com.wangchen.auth;

import com.wangchen.common.BusinessException;
import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.util.Arrays;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Forwarding is opt-in and only accepted from explicitly trusted network peers. */
@Component
public class ClientIpResolver {
    private final boolean forwarded;
    private final List<String> proxies;

    public ClientIpResolver(@Value("${wangchen.auth.trust-forwarded-headers:false}") boolean forwarded,
                            @Value("${wangchen.auth.trusted-proxies:}") String proxies) {
        this.forwarded = forwarded;
        this.proxies = Arrays.stream(proxies.split(",")).map(String::strip).filter(s -> !s.isEmpty()).toList();
        for (String proxy : this.proxies) matches("127.0.0.1", proxy);
    }

    public String resolve(HttpServletRequest request) {
        String peer = normalize(request.getRemoteAddr());
        if (!forwarded || !trusted(peer)) return peer;
        String header = request.getHeader("X-Forwarded-For");
        if (header == null || header.isBlank()) return peer;
        if (header.length() > 4096) throw invalid();
        String[] chain = header.split(",", -1);
        if (chain.length > 32) throw invalid();
        // Peel only trusted hops from the right. A client-prepended address cannot win.
        for (int i = chain.length - 1; i >= 0 && trusted(peer); i--) peer = normalize(chain[i]);
        return peer;
    }

    private boolean trusted(String ip) { return proxies.stream().anyMatch(cidr -> matches(ip, cidr)); }

    private static boolean matches(String ip, String cidr) {
        String[] parts = cidr.split("/", -1);
        if (parts.length > 2) throw new IllegalArgumentException("Invalid trusted proxy CIDR");
        byte[] network = address(normalize(parts[0])).getAddress();
        int bits = parts.length == 1 ? network.length * 8 : Integer.parseInt(parts[1]);
        if (bits < 0 || bits > network.length * 8) throw new IllegalArgumentException("Invalid proxy prefix");
        byte[] candidate = address(ip).getAddress();
        if (network.length != candidate.length) return false;
        for (int i = 0; i < network.length && bits > 0; i++, bits -= 8) {
            int mask = 0xff << (8 - Math.min(bits, 8));
            if ((network[i] & mask) != (candidate[i] & mask)) return false;
        }
        return true;
    }

    public static String normalize(String supplied) {
        if (supplied == null) throw invalid();
        String ip = supplied.strip().toLowerCase(java.util.Locale.ROOT);
        if (ip.startsWith("[")) {
            int end = ip.indexOf(']');
            if (end < 0 || !ip.substring(end + 1).matches("(?::[0-9]{1,5})?")) throw invalid();
            ip = ip.substring(1, end);
        } else if (ip.matches("[0-9.]+:[0-9]{1,5}")) ip = ip.substring(0, ip.lastIndexOf(':'));
        if (ip.contains("%")) ip = ip.substring(0, ip.indexOf('%'));
        if (!ip.contains(":")) {
            if (!ip.matches("[0-9]{1,3}(?:[.][0-9]{1,3}){3}")) throw invalid();
            String[] octets = ip.split("[.]");
            for (int i = 0; i < octets.length; i++) {
                int value = Integer.parseInt(octets[i]);
                if (value > 255) throw invalid();
                octets[i] = Integer.toString(value);
            }
            return String.join(".", octets);
        }
        if (!ip.matches("[a-f0-9:.]+")) throw invalid();
        InetAddress parsed = address(ip);
        if (parsed.isLoopbackAddress()) return "127.0.0.1";
        return parsed.getHostAddress().toLowerCase(java.util.Locale.ROOT);
    }

    private static InetAddress address(String ip) {
        try { return InetAddress.getByName(ip); }
        catch (java.net.UnknownHostException error) { throw invalid(); }
    }
    private static BusinessException invalid() { return new BusinessException(400, "无法识别客户端 IP 地址"); }
}

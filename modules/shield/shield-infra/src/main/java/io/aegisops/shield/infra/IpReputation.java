package io.aegisops.shield.infra;

import io.aegisops.core.infra.Checks;
import io.aegisops.core.infra.IpAddresses;

/** Answer of GetIpReputation (shield.proto), used by the AI agent before blocking. */
public record IpReputation(String ip, boolean blocked, int anomaliesLast24h) {

    public IpReputation {
        Checks.isTrue(IpAddresses.isValid(ip), "not a valid IP address: " + ip);
        Checks.notNegative(anomaliesLast24h, "anomaliesLast24h");
    }
}

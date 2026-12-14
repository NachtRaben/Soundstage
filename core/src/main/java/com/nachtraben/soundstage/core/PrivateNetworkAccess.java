package com.nachtraben.soundstage.core;

import com.sedmelluq.discord.lavaplayer.track.AudioReference;

public final class PrivateNetworkAccess {

    public static final String REFUSED_BY_SERVER = "chat.soundstage.refused.private_network";

    public static final String REFUSED_NOT_OPERATOR = "chat.soundstage.refused.private_network_operator";

    public static final String REFUSED_PLATFORM = "chat.soundstage.refused.private_network_platform";

    public static final String REFUSED_HOST_FORM = "chat.soundstage.refused.host_form";

    private PrivateNetworkAccess() {}

    public static boolean permits(boolean allowPrivateNetworkHosts, boolean operator) {
        return allowPrivateNetworkHosts && operator;
    }

    public static AudioReference reference(String identifier, boolean allowPrivateNetworkHosts, boolean operator) {
        return permits(allowPrivateNetworkHosts, operator)
                ? new AdmittedReference(identifier, null, null)
                : new AudioReference(identifier, null);
    }

    // A web link the server cannot read one way (Link): no host, a host two readers might read apart, a bad port.
    public static boolean unreadableHost(String identifier) {
        return identifier != null && Link.isWebLink(identifier.strip()) && Link.parse(identifier) == null;
    }

    public static String messageFor(Throwable failure, boolean allowPrivateNetworkHosts) {
        for (Throwable at = failure; at != null; at = at.getCause() == at ? null : at.getCause()) {
            if (at instanceof PrivateAddressRefusedException refused) {
                if (refused.platform()) return REFUSED_PLATFORM;
                return allowPrivateNetworkHosts ? REFUSED_NOT_OPERATOR : REFUSED_BY_SERVER;
            }
        }
        return null;
    }
}

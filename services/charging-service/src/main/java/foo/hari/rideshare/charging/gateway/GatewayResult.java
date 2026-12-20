package foo.hari.rideshare.charging.gateway;

/** A final answer from the gateway. The reason is only set when it declined the charge. */
public record GatewayResult(boolean succeeded, String reference, String reason) {}

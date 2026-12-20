package foo.hari.rideshare.charging.gateway;

/** The gateway gave no clear answer, so the charge may or may not have gone through. */
public class GatewayUnavailableException extends RuntimeException {

    public GatewayUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}

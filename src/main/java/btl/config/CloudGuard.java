package btl.config;

/**
 * The safety switch. Every cloud client calls check() before it sends anything.
 * If confirmFreeTier is false in config.jsonc, nothing is sent.
 */
public final class CloudGuard {

    private CloudGuard() {
    }

    public static void check(Config cfg, String provider) {
        if (!cfg.confirmFreeTier) {
            throw new Config.ConfigException(
                    "Refusing to call '" + provider + "': confirmFreeTier is false in config.jsonc.\n"
                    + "Set it to true only after checking that billing is NOT enabled on your account.\n"
                    + "(On Google, enabling billing silently ends the free tier. See README.)");
        }
    }
}

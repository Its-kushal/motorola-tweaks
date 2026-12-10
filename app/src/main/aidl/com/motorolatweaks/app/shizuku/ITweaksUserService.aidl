package com.motorolatweaks.app.shizuku;

interface ITweaksUserService {
    String runCommand(in String[] command) = 1;
    String setUserDataEnabled(int subId, boolean enabled) = 2;
    String getAllowedNetworkTypesBitmask(int subId) = 3;
    String setAllowedNetworkTypesBitmask(int subId, long bitmask) = 4;
    void destroy() = 16777114;
}

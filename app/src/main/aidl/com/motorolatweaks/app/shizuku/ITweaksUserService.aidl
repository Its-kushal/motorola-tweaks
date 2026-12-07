package com.motorolatweaks.app.shizuku;

interface ITweaksUserService {
    String runCommand(in String[] command) = 1;
    void destroy() = 16777114;
}

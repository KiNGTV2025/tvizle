package tr.hizli.kurulum;

interface IMyUserService {
    void setInstaller(String packageName, String installerPackageName);
    void execCommand(String command);
    void destroy();
}

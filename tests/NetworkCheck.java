import ir.zabanfly.voice.VoiceModels;
import ir.zabanfly.voice.VoiceModels.Pack;
import java.io.*;
public class NetworkCheck {
    public static void main(String[] args) throws Exception {
        File root=java.nio.file.Files.createTempDirectory("asr-fetch").toFile();
        VoiceModels cache=new VoiceModels(root);
        Pack p=VoiceModels.find(args.length>0?args[0]:"en-fa");
        File model=cache.download(p,(n,total)->true);
        if(VoiceModels.identify(model)!=p)throw new AssertionError();
        System.out.println("PASS "+p.fileName+" received and verified, "+model.length()+" bytes");
        cache.remove(p);
        if(!root.delete())throw new AssertionError();
    }
}

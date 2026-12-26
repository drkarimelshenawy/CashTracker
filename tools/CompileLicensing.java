import javax.tools.ToolProvider;
import java.nio.file.*;
public class CompileLicensing {
 public static void main(String[] args)throws Exception{
  var compiler=ToolProvider.getSystemJavaCompiler();if(compiler==null)throw new IllegalStateException("JDK compiler unavailable");
  int r=compiler.run(null,System.out,System.err,args);if(r!=0)throw new IllegalStateException("compile failed: "+r);
 }
}

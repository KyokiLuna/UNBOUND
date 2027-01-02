import org.junit.platform.launcher.core.*;
import org.junit.platform.launcher.listeners.*;
import org.junit.platform.engine.discovery.DiscoverySelectors;
import java.io.PrintWriter;
class Check {
 public static void main(String[] args) {
  var builder=LauncherDiscoveryRequestBuilder.request();
  for(var name:args)builder.selectors(DiscoverySelectors.selectClass("dev.kyoki.unbound."+name));
  var listener=new SummaryGeneratingListener();
  try(var session=LauncherFactory.openSession()){session.getLauncher().execute(builder.build(),listener);}
  var s=listener.getSummary();
  var out=new PrintWriter(System.out,true);s.printTo(out);s.printFailuresTo(out,15);
  System.exit(s.getTestsSucceededCount()>=args.length && s.getTestsFoundCount()==s.getTestsSucceededCount() && s.getTotalFailureCount()==0 ? 0:1);
 }
}

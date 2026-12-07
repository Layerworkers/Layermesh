package de.farmmanager.app;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class PrintMonitorTest {
 @Test public void classify()throws Exception{
  assertEquals("finished",PrintMonitor.terminal(new JSONObject("{\"print_status\":2}")));
  assertEquals("failed",PrintMonitor.terminal(new JSONObject("{\"print_status\":3,\"reason\":\"Filament empty\"}")));
  assertEquals("cancelled",PrintMonitor.terminal(new JSONObject("{\"print_status\":3,\"reason\":0}")));
  assertEquals("",PrintMonitor.terminal(new JSONObject("{\"print_status\":1}")));
 }
}
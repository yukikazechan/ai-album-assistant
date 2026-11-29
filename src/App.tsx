import { Toaster } from "@/components/ui/toaster";
import { Toaster as Sonner } from "@/components/ui/sonner";
import { TooltipProvider } from "@/components/ui/tooltip";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { BrowserRouter, Routes, Route } from "react-router-dom";
import Index from "./pages/Index";
import NotFound from "./pages/NotFound";

const queryClient = new QueryClient();

import { useEffect, useState } from "react";
import { Command } from '@tauri-apps/plugin-shell';

function SidecarSpawner({ onReady }: { onReady: () => void }) {
  useEffect(() => {
    let mounted = true;

    const startBackend = async () => {
      try {
        console.log("Attempting to spawn backend sidecar...");
        const command = Command.sidecar("backend-server");
        const child = await command.spawn();
        console.log("Backend spawned, PID:", child.pid);
      } catch (e) {
        console.error("Sidecar spawn error:", e);
      }
    };

    const checkHealth = async () => {
      const start = Date.now();
      while (mounted) {
        try {
          // Try to fetch a lightweight endpoint
          const res = await fetch("http://localhost:8000/openapi.json", { method: "HEAD" });
          if (res.ok || res.status === 405) { // 405 for HEAD is fine, means server listens
            console.log("Backend is ready!");
            onReady();
            return;
          }
        } catch (e) {
          // Ignore conn refused
        }

        if (Date.now() - start > 30000) {
          console.error("Backend timeout");
          // Show error? For now just let it through to fail visibly or keep waiting?
          // Let's keep waiting but users might panic.
        }
        await new Promise(r => setTimeout(r, 1000));
      }
    };

    // startBackend().then(() => {
    //   // Start polling after spawn attempt (Rust spawns it)
    //   checkHealth();
    // });
    checkHealth();

    return () => { mounted = false; };
  }, [onReady]);
  return null;
}

const App = () => {
  const [isBackendReady, setIsBackendReady] = useState(false);

  return (
    <QueryClientProvider client={queryClient}>
      <TooltipProvider>
        <Toaster />
        <Sonner />
        <BrowserRouter>
          <SidecarSpawner onReady={() => setIsBackendReady(true)} />
          {!isBackendReady ? (
            <div className="flex flex-col items-center justify-center h-screen space-y-4">
              <div className="text-xl font-semibold">Starting AI Backend...</div>
              <div className="text-sm text-gray-500">First launch may take a few seconds</div>
              {/* Optional spinner */}
              <div className="animate-spin rounded-full h-8 w-8 border-b-2 border-primary"></div>
            </div>
          ) : (
            <Routes>
              <Route path="/" element={<Index />} />
              {/* ADD ALL CUSTOM ROUTES ABOVE THE CATCH-ALL "*" ROUTE */}
              <Route path="*" element={<NotFound />} />
            </Routes>
          )}
        </BrowserRouter>
      </TooltipProvider>
    </QueryClientProvider>
  );
};

export default App;

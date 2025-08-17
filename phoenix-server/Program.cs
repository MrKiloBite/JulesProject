using System;
using System.Net;
using System.Net.Sockets;
using System.Threading.Tasks;

public class PhoenixServer
{
    private const int Port = 19988;

    public static async Task Main(string[] args)
    {
        TcpListener server = new TcpListener(IPAddress.Any, Port);
        server.Start();
        Console.WriteLine($"Phoenix Server started on port {Port}. Waiting for connections...");

        try
        {
            // Accept the first client (Android device)
            Console.WriteLine("Waiting for the Android client to connect...");
            TcpClient androidClient = await server.AcceptTcpClientAsync();
            Console.WriteLine("Android client connected.");

            // Accept the second client (Admin desktop)
            Console.WriteLine("Waiting for the Admin client to connect...");
            TcpClient adminClient = await server.AcceptTcpClientAsync();
            Console.WriteLine("Admin client connected. Starting data relay.");

            // Get streams for both clients
            NetworkStream androidStream = androidClient.GetStream();
            NetworkStream adminStream = adminClient.GetStream();

            // Start relaying data in both directions
            Task androidToAdmin = RelayDataAsync(androidStream, adminStream, "Android -> Admin");
            Task adminToAndroid = RelayDataAsync(adminStream, androidStream, "Admin -> Android");

            // Wait for either relay to finish (which indicates a disconnect)
            await Task.WhenAny(androidToAdmin, adminToAndroid);

        }
        catch (Exception ex)
        {
            Console.WriteLine($"An error occurred: {ex.Message}");
        }
        finally
        {
            server.Stop();
            Console.WriteLine("Server stopped.");
        }
    }

    private static async Task RelayDataAsync(NetworkStream source, NetworkStream destination, string direction)
    {
        byte[] buffer = new byte[8192]; // 8KB buffer
        int bytesRead;

        try
        {
            while ((bytesRead = await source.ReadAsync(buffer, 0, buffer.Length)) > 0)
            {
                await destination.WriteAsync(buffer, 0, bytesRead);
                // Console.WriteLine($"Relayed {bytesRead} bytes ({direction})"); // Uncomment for verbose logging
            }
        }
        catch (Exception ex)
        {
            // This will typically happen when one of the clients disconnects.
            Console.WriteLine($"Connection closed in direction {direction}. Reason: {ex.GetType().Name}");
        }
        finally
        {
            Console.WriteLine($"Relay {direction} stopped.");
        }
    }
}

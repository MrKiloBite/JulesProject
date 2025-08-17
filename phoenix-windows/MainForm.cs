using System;
using System.Drawing;
using System.IO;
using System.Net.Sockets;
using System.Threading;
using System.Threading.Tasks;
using System.Windows.Forms;
using NAudio.Wave;

namespace PhoenixAdmin
{
    public partial class MainForm : Form
    {
        private const string SERVER_HOST = "192.168.1.100"; // TODO: Make configurable
        private const int SERVER_PORT = 19988;

        private TcpClient _client;
        private NetworkStream _stream;
        private Task _receiveTask;
        private CancellationTokenSource _cancellationTokenSource;

        private PictureBox _pictureBox;
        private Button _btnConnect;
        private GroupBox _gbQuality;
        private RadioButton _rbHigh, _rbMedium, _rbLow;
        private CheckBox _chkTogMic, _chkTogInternalAudio;

        // NAudio components
        private WaveOutEvent _waveOut;
        private BufferedWaveProvider _micWaveProvider;
        private BufferedWaveProvider _internalAudioWaveProvider;

        public MainForm()
        {
            InitializeComponent();
            InitializeAudio();
        }

        private void InitializeComponent()
        {
            this.Text = "Phoenix Admin Client";
            this.Size = new Size(800, 600);
            this.FormBorderStyle = FormBorderStyle.FixedSingle;
            this.MaximizeBox = false;

            _pictureBox = new PictureBox
            {
                Location = new Point(10, 10),
                Size = new Size(640, 480),
                BorderStyle = BorderStyle.FixedSingle,
                SizeMode = PictureBoxSizeMode.Zoom
            };

            _btnConnect = new Button { Text = "Connect", Location = new Point(660, 10) };
            _btnConnect.Click += BtnConnect_Click;

            _gbQuality = new GroupBox { Text = "Quality", Location = new Point(660, 50), Size = new Size(120, 100) };
            _rbLow = new RadioButton { Text = "Low", Location = new Point(10, 20) };
            _rbMedium = new RadioButton { Text = "Medium", Location = new Point(10, 45), Checked = true };
            _rbHigh = new RadioButton { Text = "High", Location = new Point(10, 70) };
            _rbLow.CheckedChanged += Quality_CheckedChanged;
            _rbMedium.CheckedChanged += Quality_CheckedChanged;
            _rbHigh.CheckedChanged += Quality_CheckedChanged;
            _gbQuality.Controls.Add(_rbLow);
            _gbQuality.Controls.Add(_rbMedium);
            _gbQuality.Controls.Add(_rbHigh);

            _chkTogMic = new CheckBox { Text = "Mic Audio", Location = new Point(660, 160), Checked = true };
            _chkTogInternalAudio = new CheckBox { Text = "Device Audio", Location = new Point(660, 190), Checked = true };
            _chkTogMic.CheckedChanged += AudioToggle_CheckedChanged;
            _chkTogInternalAudio.CheckedChanged += AudioToggle_CheckedChanged;

            this.Controls.Add(_pictureBox);
            this.Controls.Add(_btnConnect);
            this.Controls.Add(_gbQuality);
            this.Controls.Add(_chkTogMic);
            this.Controls.Add(_chkTogInternalAudio);

            this.FormClosing += (s, e) => Disconnect();
        }

        private void InitializeAudio()
        {
            var waveFormat = new WaveFormat(44100, 16, 1); // PCM 44.1kHz 16-bit mono
            _micWaveProvider = new BufferedWaveProvider(waveFormat) { BufferDuration = TimeSpan.FromSeconds(5), DiscardOnBufferOverflow = true };
            _internalAudioWaveProvider = new BufferedWaveProvider(waveFormat) { BufferDuration = TimeSpan.FromSeconds(5), DiscardOnBufferOverflow = true };

            var mixer = new MixingSampleProvider(new[] {
                _micWaveProvider.ToSampleProvider(),
                _internalAudioWaveProvider.ToSampleProvider()
            });

            _waveOut = new WaveOutEvent();
            _waveOut.Init(mixer);
            _waveOut.Play();
        }

        private async void BtnConnect_Click(object sender, EventArgs e)
        {
            if (_client == null || !_client.Connected)
            {
                await Connect();
            }
            else
            {
                Disconnect();
            }
        }

        private async Task Connect()
        {
            try
            {
                _btnConnect.Text = "Connecting...";
                _btnConnect.Enabled = false;
                _cancellationTokenSource = new CancellationTokenSource();

                _client = new TcpClient();
                await _client.ConnectAsync(SERVER_HOST, SERVER_PORT);
                _stream = _client.GetStream();

                // Send initial control settings
                SendInitialSettings();

                _receiveTask = Task.Run(() => ReceiveLoop(_cancellationTokenSource.Token));

                _btnConnect.Text = "Disconnect";
            }
            catch (Exception ex)
            {
                MessageBox.Show($"Failed to connect: {ex.Message}");
                Disconnect();
            }
            finally
            {
                _btnConnect.Enabled = true;
            }
        }

        private void Disconnect()
        {
            if (_client == null) return;

            _cancellationTokenSource?.Cancel();
            _receiveTask?.Wait(1000);
            _stream?.Close();
            _client?.Close();
            _client = null;

            if (this.InvokeRequired) {
                this.BeginInvoke((Action)(() => {
                    _btnConnect.Text = "Connect";
                    _pictureBox.Image = null;
                }));
            } else {
                _btnConnect.Text = "Connect";
                _pictureBox.Image = null;
            }
        }

        private async void ReceiveLoop(CancellationToken token)
        {
            try
            {
                while (!token.IsCancellationRequested)
                {
                    // Read packet according to protocol
                    byte packetType = (byte)_stream.ReadByte();

                    byte[] lengthBytes = new byte[4];
                    await _stream.ReadAsync(lengthBytes, 0, 4, token);
                    int payloadLength = BitConverter.ToInt32(lengthBytes, 0);

                    byte[] payload = new byte[payloadLength];
                    int bytesRead = 0;
                    while(bytesRead < payloadLength)
                    {
                        bytesRead += await _stream.ReadAsync(payload, bytesRead, payloadLength - bytesRead, token);
                    }

                    ProcessPacket(packetType, payload);
                }
            }
            catch (IOException) { /* Connection closed */ }
            catch (OperationCanceledException) { /* Disconnecting */ }
            catch (Exception) { /* Unexpected error */ }
            finally
            {
                Disconnect();
            }
        }

        private void ProcessPacket(byte packetType, byte[] payload)
        {
            switch (packetType)
            {
                case 0x01: // Screen Frame
                    try
                    {
                        using (var ms = new MemoryStream(payload))
                        {
                            var image = Image.FromStream(ms);
                            _pictureBox.BeginInvoke((Action)(() => {
                                _pictureBox.Image?.Dispose();
                                _pictureBox.Image = (Image)image.Clone();
                            }));
                        }
                    } catch {} // Ignore image format errors
                    break;
                case 0x02: // Mic Audio
                    _micWaveProvider.AddSamples(payload, 0, payload.Length);
                    break;
                case 0x03: // Internal Audio
                    _internalAudioWaveProvider.AddSamples(payload, 0, payload.Length);
                    break;
            }
        }

        private void SendInitialSettings()
        {
            Quality_CheckedChanged(_rbLow.Checked ? _rbLow : _rbMedium.Checked ? _rbMedium : _rbHigh, EventArgs.Empty);
            AudioToggle_CheckedChanged(_chkTogMic, EventArgs.Empty);
            AudioToggle_CheckedChanged(_chkTogInternalAudio, EventArgs.Empty);
        }

        private void Quality_CheckedChanged(object sender, EventArgs e)
        {
            if (sender is RadioButton rb && rb.Checked)
            {
                byte value = 0x01; // Medium (default)
                if (rb == _rbLow) value = 0x00;
                if (rb == _rbHigh) value = 0x02;
                SendCommand(0x01, value);
            }
        }

        private void AudioToggle_CheckedChanged(object sender, EventArgs e)
        {
            if (sender is CheckBox chk)
            {
                byte commandId = (chk == _chkTogMic) ? (byte)0x02 : (byte)0x03;
                byte value = chk.Checked ? (byte)0x01 : (byte)0x00;
                SendCommand(commandId, value);
            }
        }

        private async void SendCommand(byte commandId, byte value)
        {
            if (_stream == null || !_stream.CanWrite) return;
            try
            {
                var payload = new byte[] { commandId, value };

                var packet = new MemoryStream();
                packet.WriteByte(0x10); // Packet Type: Control
                packet.Write(BitConverter.GetBytes(payload.Length), 0, 4); // Payload Length
                packet.Write(payload, 0, payload.Length); // Payload

                var packetBytes = packet.ToArray();
                await _stream.WriteAsync(packetBytes, 0, packetBytes.Length);
            }
            catch (Exception) { /* Handle write error */ }
        }
    }
}
